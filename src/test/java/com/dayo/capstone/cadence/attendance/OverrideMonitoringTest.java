package com.dayo.capstone.cadence.attendance;

import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.enums.OverrideFlagRoute;
import com.dayo.capstone.cadence.attendance.enums.OverrideFlagStatus;
import com.dayo.capstone.cadence.attendance.enums.VerificationMethod;
import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.OverrideReviewFlag;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.OverrideReviewFlagRepository;
import com.dayo.capstone.cadence.attendance.service.OverrideMonitoringService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/** PRD Sections 6.6 and 18.1: override-rate monitoring, per facilitator per institution. */
class OverrideMonitoringTest extends IntegrationTestBase {

    @Autowired OverrideMonitoringService monitoring;
    @Autowired OverrideReviewFlagRepository flags;
    @Autowired AttendanceRecordRepository records;
    @Autowired CohortEnrollmentRepository enrollments;
    @Autowired JdbcTemplate jdbc;

    Institution inst, other;
    Cohort c1, c2, unrelated;
    Subject subject;
    User owner, facilitator, wide, scopedC1, scopedUnrelated, noPermission, suspendedReviewer;
    List<User> students;

    @BeforeEach
    void setUp() {
        inst = institution(unique("Monitor College"));
        other = institution(unique("Other College"));
        c1 = cohort(inst);
        c2 = cohort(inst);
        unrelated = cohort(inst);
        subject = subject(inst);
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        facilitator = user("fac");
        member(facilitator, inst, Role.FACILITATOR);
        wide = admin("wide", null);
        scopedC1 = admin("scopedC1", c1);
        scopedUnrelated = admin("scopedUnrelated", unrelated);
        noPermission = user("noPermission");
        member(noPermission, inst, Role.ADMIN);
        grant(noPermission, inst, Permission.VIEW_INSTITUTION_ANALYTICS);
        suspendedReviewer = admin("suspendedReviewer", null);
        var m = membershipRepository.findByUserAndInstitution(suspendedReviewer, inst).orElseThrow();
        m.setActive(false);
        membershipRepository.save(m);
        students = new ArrayList<>();
        for (int i = 0; i < 25; i++) students.add(user("s" + i));
    }

    private User admin(String label, Cohort cohort) {
        User u = user(label);
        member(u, inst, Role.ADMIN);
        grant(u, inst, cohort, Permission.REVIEW_ATTENDANCE_OVERRIDES);
        return u;
    }

    /** {@code total} records on a new session of {@code fac}'s in {@code cohort}; the first {@code overrides} by {@code by}. */
    private Session records(Cohort cohort, User fac, int total, int overrides, User by, LocalDateTime at) {
        Session s = session(cohort, subject(cohort.getInstitution()), fac);
        for (int i = 0; i < total; i++) {
            AttendanceRecord r = new AttendanceRecord();
            r.setSession(s);
            r.setStudent(students.get(i));
            r.setSubmittedAt(at);
            if (i < overrides) {
                r.setStatus(AttendanceStatus.PRESENT);
                r.setVerificationMethod(VerificationMethod.MANUAL_OVERRIDE);
                r.setOverrideReason("test");
                r.setOverriddenBy(by);
            } else {
                r.setStatus(AttendanceStatus.PRESENT);
                r.setVerificationMethod(VerificationMethod.CODE);
            }
            records.save(r);
        }
        return s;
    }

    private Session records(Cohort cohort, int total, int overrides) {
        return records(cohort, facilitator, total, overrides, facilitator, LocalDateTime.now());
    }

    private List<OverrideReviewFlag> flagsFor(User fac, Institution i) {
        return flags.findAll().stream()
                .filter(f -> f.getFacilitator().getId().equals(fac.getId()) && f.getInstitution().getId().equals(i.getId()))
                .toList();
    }

    private Set<Long> notified(OverrideReviewFlag flag) {
        return Set.copyOf(jdbc.queryForList("SELECT recipient_id FROM notification WHERE type = 'OVERRIDE_REVIEW_FLAGGED' "
                + "AND link_public_id = ?", Long.class, flag.getPublicId()));
    }

    private void awaitNotified(OverrideReviewFlag flag, int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (notified(flag).size() < expected) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("expected " + expected + " notifications, got " + notified(flag));
            Thread.sleep(50);
        }
        Thread.sleep(300);
    }

    private Set<Long> ids(User... users) {
        return Set.copyOf(java.util.Arrays.stream(users).map(User::getId).toList());
    }

    @Test
    void aboveFifteenPercentOfTwentyRecordsRaisesAFlagRoutedToReviewersOfThoseCohorts() throws Exception {
        records(c1, 10, 2);
        records(c2, 10, 2); // 4 of 20 = 20%
        // The facilitator also administers here and holds the review permission:
        // they still never review their own pattern.
        var fm = membershipRepository.findByUserAndInstitution(facilitator, inst).orElseThrow();
        fm.setRoles(new java.util.HashSet<>(Set.of(Role.FACILITATOR, Role.ADMIN)));
        membershipRepository.save(fm);
        grant(facilitator, inst, Permission.REVIEW_ATTENDANCE_OVERRIDES);
        OverrideReviewFlag flag = monitoring.evaluate(inst.getId(), facilitator.getId()).orElseThrow();
        assertThat(flag.getRoutedTo()).isEqualTo(OverrideFlagRoute.REVIEWERS);
        assertThat(flag.getStatus()).isEqualTo(OverrideFlagStatus.OPEN);
        assertThat(flag.getOverrideCount()).isEqualTo(4);
        assertThat(flag.getRecordCount()).isEqualTo(20);

        // Institution-wide and c1-scoped reviewers; not the reviewer of an unrelated
        // cohort, an admin without the permission, a suspended reviewer, the owner
        // (a reviewer exists), or the facilitator.
        awaitNotified(flag, 2);
        assertThat(notified(flag)).isEqualTo(ids(wide, scopedC1));

        // The routing decision is audited, with counts and no names.
        assertThat(auditLogRepository.findAll()).filteredOn(a -> "OverrideReviewFlag".equals(a.getEntityType())
                        && flag.getPublicId().toString().equals(a.getEntityPublicId()))
                .singleElement().satisfies(a -> {
                    assertThat(a.getActorPublicId()).isNull();
                    assertThat(a.getAfterState()).contains("\"routedTo\":\"REVIEWERS\"", "\"reviewers\":2",
                            "\"overrides\":4", "\"records\":20", facilitator.getPublicId().toString());
                });
    }

    @Test
    void theThresholdIsAboveFifteenPercentWithAtLeastTwentyRecords() {
        records(c1, 19, 19); // every one overridden, but under the minimum sample
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isEmpty();
        records(c2, 1, 0); // 19 of 20
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isPresent();

        User f2 = user("f2");
        member(f2, inst, Role.FACILITATOR);
        records(c1, f2, 20, 3, f2, LocalDateTime.now()); // exactly 15%: not above
        assertThat(monitoring.evaluate(inst.getId(), f2.getId())).isEmpty();
        records(c2, f2, 20, 4, f2, LocalDateTime.now()); // 7 of 40 = 17.5%
        assertThat(monitoring.evaluate(inst.getId(), f2.getId())).isPresent();
    }

    @Test
    void onlyTheFacilitatorsOwnOverridesOnTheirOwnSessionsInTheWindowAtThisInstitutionCount() {
        // Someone else's overrides on their sessions don't count against them.
        records(c1, facilitator, 20, 10, owner, LocalDateTime.now());
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isEmpty();
        // Records older than the window don't count.
        records(c2, facilitator, 20, 20, facilitator, LocalDateTime.now().minusDays(31));
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isEmpty();

        // The same facilitator at another institution: its sessions never count here,
        // and that institution gets its own flag.
        member(facilitator, other, Role.FACILITATOR);
        User otherOwner = user("otherOwner");
        member(otherOwner, other, Role.SUPER_ADMIN);
        Cohort elsewhere = cohort(other);
        records(elsewhere, facilitator, 20, 10, facilitator, LocalDateTime.now());
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isEmpty();
        OverrideReviewFlag there = monitoring.evaluate(other.getId(), facilitator.getId()).orElseThrow();
        assertThat(there.getInstitution().getId()).isEqualTo(other.getId());
        assertThat(there.getRoutedTo()).isEqualTo(OverrideFlagRoute.INSTITUTION_OWNERS);
        assertThat(flagsFor(facilitator, inst)).isEmpty();
    }

    @Test
    void withNoReviewerItGoesToTheOwnersAndNeverToTheFacilitator() throws Exception {
        Institution small = institution(unique("Small College"));
        User owner1 = user("owner1");
        member(owner1, small, Role.SUPER_ADMIN);
        User ownerFac = user("ownerFac"); // an owner who teaches
        member(ownerFac, small, Role.SUPER_ADMIN, Role.FACILITATOR);
        Cohort c = cohort(small);
        records(c, ownerFac, 20, 5, ownerFac, LocalDateTime.now());
        OverrideReviewFlag flag = monitoring.evaluate(small.getId(), ownerFac.getId()).orElseThrow();
        assertThat(flag.getRoutedTo()).isEqualTo(OverrideFlagRoute.INSTITUTION_OWNERS);
        awaitNotified(flag, 1);
        assertThat(notified(flag)).isEqualTo(ids(owner1));
        // The owner-facilitator can't see their own flag.
        assertThat(get("/api/attendance/override-flags/" + flag.getPublicId(), tokenIn(ownerFac, small)).status()).isEqualTo(404);
        assertThat(get("/api/attendance/override-flags", tokenIn(ownerFac, small)).body().findValuesAsText("publicId"))
                .doesNotContain(flag.getPublicId().toString());
        assertThat(get("/api/attendance/override-flags/" + flag.getPublicId(), tokenIn(owner1, small)).status()).isEqualTo(200);
    }

    @Test
    void whenTheOnlyOwnerIsTheFacilitatorItGoesToPlatformAdmins() throws Exception {
        Institution solo = institution(unique("Solo College"));
        User soloOwner = user("soloOwner");
        member(soloOwner, solo, Role.SUPER_ADMIN, Role.FACILITATOR);
        User platform = user("platform");
        platform.setPlatformAdmin(true);
        userRepository.save(platform);
        Cohort c = cohort(solo);
        records(c, soloOwner, 20, 6, soloOwner, LocalDateTime.now());
        OverrideReviewFlag flag = monitoring.evaluate(solo.getId(), soloOwner.getId()).orElseThrow();
        assertThat(flag.getRoutedTo()).isEqualTo(OverrideFlagRoute.PLATFORM_ADMINS);

        String pt = login(platform);
        assertThat(get("/api/platform/override-flags", pt).body().findValuesAsText("publicId")).contains(flag.getPublicId().toString());
        // Reading it is recorded as PLATFORM_ACCESS on that institution, and no other.
        assertThat(auditLogRepository.findAll()).filteredOn(a -> a.getAction() == com.dayo.capstone.cadence.audit.enums.AuditAction.PLATFORM_ACCESS
                        && platform.getPublicId().toString().equals(a.getActorPublicId()))
                .singleElement().satisfies(a -> {
                    assertThat(a.getEntityPublicId()).isEqualTo(solo.getPublicId().toString());
                    assertThat(a.getAfterState()).isEqualTo("{\"view\":\"override-flags\"}");
                });
        assertThat(call("POST", "/api/platform/override-flags/" + flag.getPublicId() + "/acknowledge",
                null, pt).text("status")).isEqualTo("ACKNOWLEDGED");
        assertThat(call("POST", "/api/platform/override-flags/" + flag.getPublicId() + "/resolve",
                Map.of("note", "Talked it through"), pt).text("status")).isEqualTo("RESOLVED");
        // Both decisions are audited as the platform admin, with the statuses only (no note).
        assertThat(auditLogRepository.findAll()).filteredOn(a -> a.getAction() == com.dayo.capstone.cadence.audit.enums.AuditAction.UPDATE
                        && platform.getPublicId().toString().equals(a.getActorPublicId())
                        && flag.getPublicId().toString().equals(a.getEntityPublicId()))
                .extracting(a -> a.getActorRole() + " " + a.getEntityType() + " " + a.getBeforeState() + " -> " + a.getAfterState())
                .containsExactlyInAnyOrder(
                        "[PLATFORM_ADMIN] OverrideReviewFlag {\"status\":\"OPEN\"} -> {\"status\":\"ACKNOWLEDGED\"}",
                        "[PLATFORM_ADMIN] OverrideReviewFlag {\"status\":\"ACKNOWLEDGED\"} -> {\"status\":\"RESOLVED\"}");
        // A flag routed to reviewers isn't the platform's to act on.
        records(c1, 20, 5);
        OverrideReviewFlag local = monitoring.evaluate(inst.getId(), facilitator.getId()).orElseThrow();
        assertThat(call("POST", "/api/platform/override-flags/" + local.getPublicId() + "/acknowledge", null, pt).status()).isEqualTo(404);
        // And only platform admins reach the platform list.
        assertThat(get("/api/platform/override-flags", tokenIn(owner, inst)).status()).isEqualTo(403);
    }

    @Test
    void oneFlagPerFacilitatorPerWindowEvenAfterItIsResolvedAndUnderConcurrency() throws Exception {
        records(c1, 20, 5);
        var a = CompletableFuture.supplyAsync(() -> monitoring.evaluate(inst.getId(), facilitator.getId()));
        var b = CompletableFuture.supplyAsync(() -> monitoring.evaluate(inst.getId(), facilitator.getId()));
        assertThat(List.of(a.get().isPresent(), b.get().isPresent())).containsExactlyInAnyOrder(true, false);
        OverrideReviewFlag flag = flagsFor(facilitator, inst).get(0);

        records(c2, 20, 20);
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isEmpty();
        assertThat(call("POST", "/api/attendance/override-flags/" + flag.getPublicId() + "/resolve",
                Map.of("note", "ok"), tokenIn(wide, inst)).status()).isEqualTo(200);
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).isEmpty();
        assertThat(flagsFor(facilitator, inst)).hasSize(1);
    }

    @Test
    void reviewersSeeWhatTheirScopeAllowsAndMoveTheFlagThroughItsStatuses() {
        records(c1, 10, 3);
        records(c2, 10, 1);
        OverrideReviewFlag flag = monitoring.evaluate(inst.getId(), facilitator.getId()).orElseThrow();
        String path = "/api/attendance/override-flags/" + flag.getPublicId();

        Resp full = get(path, tokenIn(wide, inst));
        assertThat(full.body().get("overrideCount").asInt()).isEqualTo(4);
        assertThat(full.body().get("ratePercent").asInt()).isEqualTo(20);
        assertThat(full.body().get("targetPercent").asInt()).isEqualTo(10);
        assertThat(full.body().get("alertPercent").asInt()).isEqualTo(15);
        assertThat(full.body().get("cohorts").findValuesAsText("cohortName")).containsExactlyInAnyOrder(c1.getName(), c2.getName());
        assertThat(get(path, tokenIn(owner, inst)).status()).isEqualTo(200);

        // Cohort-scoped: only their cohort's figures, no totals.
        Resp scoped = get(path, tokenIn(scopedC1, inst));
        assertThat(scoped.status()).isEqualTo(200);
        assertThat(scoped.body().get("cohorts").findValuesAsText("cohortName")).containsExactly(c1.getName());
        assertThat(scoped.body().get("overrideCount").isNull()).isTrue();
        assertThat(scoped.body().get("ratePercent").isNull()).isTrue();

        // Nothing for an unrelated cohort's reviewer, an admin without the permission,
        // the facilitator (even holding the permission), or another institution.
        assertThat(get(path, tokenIn(scopedUnrelated, inst)).status()).isEqualTo(404);
        assertThat(get("/api/attendance/override-flags", tokenIn(scopedUnrelated, inst)).body().findValuesAsText("publicId"))
                .doesNotContain(flag.getPublicId().toString());
        assertThat(get(path, tokenIn(noPermission, inst)).status()).isEqualTo(404);
        var fm = membershipRepository.findByUserAndInstitution(facilitator, inst).orElseThrow();
        fm.setRoles(new java.util.HashSet<>(Set.of(Role.FACILITATOR, Role.ADMIN)));
        membershipRepository.save(fm);
        grant(facilitator, inst, Permission.REVIEW_ATTENDANCE_OVERRIDES);
        // Signed in as ADMIN holding the permission: the controller lets them in, the
        // service hides their own flag, as if it didn't exist.
        assertThat(get(path, tokenIn(facilitator, inst)).status()).isEqualTo(404);
        User otherOwner = user("otherOwner");
        member(otherOwner, other, Role.SUPER_ADMIN);
        assertThat(get(path, tokenIn(otherOwner, other)).status()).isEqualTo(404);
        assertThat(call("POST", path + "/acknowledge", null, tokenIn(otherOwner, other)).status()).isEqualTo(404);

        // OPEN → ACKNOWLEDGED → RESOLVED, each once, audited with statuses only.
        assertThat(call("POST", path + "/acknowledge", null, tokenIn(scopedC1, inst)).text("status")).isEqualTo("ACKNOWLEDGED");
        assertThat(call("POST", path + "/acknowledge", null, tokenIn(wide, inst)).status()).isEqualTo(400);
        Resp resolved = call("POST", path + "/resolve", Map.of("note", "Sensor broke that week"), tokenIn(wide, inst));
        assertThat(resolved.text("status")).isEqualTo("RESOLVED");
        assertThat(resolved.text("note")).isEqualTo("Sensor broke that week");
        assertThat(call("POST", path + "/resolve", null, tokenIn(wide, inst)).status()).isEqualTo(400);
        assertThat(auditLogRepository.findAll()).filteredOn(a -> "OverrideReviewFlag".equals(a.getEntityType())
                        && flag.getPublicId().toString().equals(a.getEntityPublicId()) && a.getActorPublicId() != null)
                .extracting(a -> a.getAfterState())
                .containsExactly("{\"status\":\"ACKNOWLEDGED\"}", "{\"status\":\"RESOLVED\"}");
    }

    @Test
    void anOverrideThroughTheApiRecordsWhoMadeItAndRaisesTheFlagWhenItCrossesTheLine() throws Exception {
        Session s = records(c1, 20, 3); // 15%: not yet
        for (User st : students.subList(0, 20)) {
            CohortEnrollment e = new CohortEnrollment();
            e.setStudent(st);
            e.setCohort(c1);
            e.setEnrolledAt(LocalDateTime.now().minusDays(1));
            enrollments.save(e);
        }
        User target = students.get(10); // a code check-in, now overridden
        Resp r = call("PUT", "/api/sessions/" + s.getPublicId() + "/attendance/" + target.getPublicId(),
                Map.of("status", "LATE", "reason", "Arrived after the code changed"), tokenIn(facilitator, inst));
        assertThat(r.status()).isEqualTo(200);
        assertThat(records.findBySessionAndStudent(s, target).orElseThrow().getOverriddenBy().getId())
                .isEqualTo(facilitator.getId());

        long deadline = System.currentTimeMillis() + 5000;
        while (flagsFor(facilitator, inst).isEmpty()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("flag never raised");
            Thread.sleep(50);
        }
        assertThat(flagsFor(facilitator, inst)).singleElement()
                .satisfies(f -> assertThat(f.getOverrideCount()).isEqualTo(4));
    }
}
