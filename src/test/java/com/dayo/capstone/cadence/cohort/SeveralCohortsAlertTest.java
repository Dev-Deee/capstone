package com.dayo.capstone.cadence.cohort;

import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.service.CohortEnrollmentService;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Item 4b: an informational alert to admins when a student gains a cohort
 * alongside another in the same institution.
 */
class SeveralCohortsAlertTest extends IntegrationTestBase {

    private static final String TYPE = "STUDENT_ADDED_TO_ANOTHER_COHORT";

    @Autowired CohortEnrollmentService enrollmentService;
    @Autowired JdbcTemplate jdbc;

    Institution inst, other;
    Cohort a1, a2, a3;
    User owner, coOwner, wide, scopedA1, scopedA2, scopedA3, enrolOnly, suspended, revoked, retiredRole, otherOwner, adminElsewhere, student;

    @BeforeEach
    void setUp() {
        inst = institution(unique("Alert College"));
        other = institution(unique("Other College"));
        a1 = named(inst, unique("Cohort A"));
        a2 = named(inst, unique("Cohort B"));
        a3 = named(inst, unique("Cohort C"));
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        coOwner = user("coOwner");
        member(coOwner, inst, Role.SUPER_ADMIN);
        wide = admin("wide", null, Permission.MANAGE_COHORTS);
        scopedA1 = admin("scopedA1", a1, Permission.MANAGE_COHORTS);
        scopedA2 = admin("scopedA2", a2, Permission.MANAGE_COHORTS);
        scopedA3 = admin("scopedA3", a3, Permission.MANAGE_COHORTS); // not involved
        enrolOnly = admin("enrolOnly", null, Permission.MANAGE_ENROLLMENTS); // wrong permission
        suspended = admin("suspended", null, Permission.MANAGE_COHORTS);
        var m = membershipRepository.findByUserAndInstitution(suspended, inst).orElseThrow();
        m.setActive(false);
        membershipRepository.save(m);
        // A grant that was taken away, and a grant of a role that was retired.
        revoked = admin("revoked", null, Permission.MANAGE_COHORTS);
        assignmentRepositoryForAdmins.findByUserAndIsActiveTrue(revoked).forEach(g -> {
            g.setActive(false);
            assignmentRepositoryForAdmins.save(g);
        });
        retiredRole = admin("retiredRole", null, Permission.MANAGE_COHORTS);
        jdbc.update("UPDATE admin_role SET is_active = false WHERE id IN (SELECT admin_role_id FROM user_admin_role_assignment "
                + "WHERE user_id = ?)", retiredRole.getId());
        otherOwner = user("otherOwner");
        member(otherOwner, other, Role.SUPER_ADMIN);
        // Holds MANAGE_COHORTS at the other institution and is a facilitator here:
        // the grant there doesn't count here.
        adminElsewhere = user("adminElsewhere");
        member(adminElsewhere, other, Role.ADMIN);
        grant(adminElsewhere, other, Permission.MANAGE_COHORTS);
        member(adminElsewhere, inst, Role.FACILITATOR);
        student = user("student");
        student.setFirstName("Ada");
        student.setLastName(unique("Student"));
        student = userRepository.save(student);
        member(student, inst, Role.STUDENT);
        auditBaseline = alertAudits().size();
    }

    private Cohort named(Institution i, String name) {
        Cohort c = cohort(i);
        c.setName(name);
        return cohortRepository.save(c);
    }

    private User admin(String label, Cohort cohort, Permission p) {
        User u = user(label);
        member(u, inst, Role.ADMIN);
        grant(u, inst, cohort, p);
        return u;
    }

    private String codeFor(Cohort c) {
        Resp r = call("POST", "/api/cohorts/invite-codes", Map.of("cohortPublicId", c.getPublicId()), tokenIn(owner, inst));
        assertThat(r.status()).isIn(200, 201);
        return r.text("code");
    }

    private Resp join(Cohort c) {
        return call("POST", "/api/cohorts/join", Map.of("inviteCode", codeFor(c)), tokenIn(student, inst));
    }

    private List<Map<String, Object>> alerts() {
        return jdbc.queryForList("SELECT recipient_id, title, body, link_route, link_public_id FROM notification "
                + "WHERE type = ? AND link_public_id = ?", TYPE, student.getPublicId());
    }

    private Set<Long> recipients() {
        return Set.copyOf(alerts().stream().map(r -> ((Number) r.get("recipient_id")).longValue()).toList());
    }

    // The alert's audit row carries no ids by design, so rows are counted from
    // a baseline taken before each test (the database is shared across tests).
    private long auditBaseline;

    private List<com.dayo.capstone.cadence.audit.model.AuditLog> alertAudits() {
        return auditLogRepository.findAll().stream()
                .filter(a -> "Notification".equals(a.getEntityType()) && a.getAfterState() != null
                        && a.getAfterState().contains(TYPE))
                .sorted(java.util.Comparator.comparing(com.dayo.capstone.cadence.audit.model.AuditLog::getId))
                .toList();
    }

    private long auditRows() {
        return alertAudits().size() - auditBaseline;
    }

    /** Waits until {@code expected} alert rows exist, then a little longer to catch extras. */
    private void awaitAlerts(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (alerts().size() < expected) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("expected " + expected + " alerts, got " + alerts().size());
            Thread.sleep(50);
        }
        Thread.sleep(400);
    }

    private Set<Long> ids(User... users) {
        return Set.copyOf(java.util.Arrays.stream(users).map(User::getId).toList());
    }

    @Test
    void joiningASecondCohortAlertsOwnersAndManageCohortsHoldersForEitherCohortOnly() throws Exception {
        assertThat(join(a1).status()).isEqualTo(200);
        assertThat(join(a2).status()).isEqualTo(200);
        awaitAlerts(5);

        // Owners, the institution-wide holder, and the holders scoped to A or B.
        // Not: the cohort C holder, the enrolment-only admin, the suspended admin,
        // revoked or retired grants, another institution's owner or admin (even one
        // who is a member here), or the student who made the change.
        assertThat(recipients()).isEqualTo(ids(owner, coOwner, wide, scopedA1, scopedA2));
        Map<String, Object> one = alerts().get(0);
        assertThat(one.get("body")).isEqualTo(student.getFullName() + " is now in " + a2.getName() + " as well as " + a1.getName() + ".");
        assertThat(alerts()).allSatisfy(r -> assertThat(r.get("link_public_id").toString()).isEqualTo(student.getPublicId().toString()));
        assertThat(alerts()).filteredOn(r -> ((Number) r.get("recipient_id")).longValue() == owner.getId())
                .singleElement().satisfies(r -> assertThat(r.get("link_route")).isEqualTo("/dashboard/super-admin/users/" + student.getPublicId()));
        assertThat(alerts()).filteredOn(r -> ((Number) r.get("recipient_id")).longValue() == wide.getId())
                .singleElement().satisfies(r -> assertThat(r.get("link_route")).isEqualTo("/dashboard/admin/people/" + student.getPublicId()));

        // The student never sees it.
        assertThat(get("/api/notifications", tokenIn(student, inst)).body().findValuesAsText("type")).doesNotContain(TYPE);

        // Audited by type only: no actor, no entity id, no names.
        assertThat(auditRows()).isEqualTo(1);
        var audit = alertAudits();
        assertThat(audit.get(audit.size() - 1)).satisfies(a -> {
            assertThat(a.getActorPublicId()).isNull();
            assertThat(a.getEntityPublicId()).isNull();
            assertThat(a.getAfterState()).isEqualTo("{\"type\":\"" + TYPE + "\"}");
        });
    }

    @Test
    void anAdminAddAlertsEveryoneButTheAdminWhoMadeIt() throws Exception {
        enrollmentService.enroll(student, a1);
        assertThat(call("POST", "/api/cohorts/" + a2.getPublicId() + "/enrollments",
                Map.of("studentPublicId", student.getPublicId()), tokenIn(owner, inst)).status()).isEqualTo(200);
        awaitAlerts(4);
        assertThat(recipients()).isEqualTo(ids(coOwner, wide, scopedA1, scopedA2));
    }

    @Test
    void aFirstEnrolmentAMoveAndAnotherInstitutionsCohortSendNothing() throws Exception {
        assertThat(join(a1).status()).isEqualTo(200); // first enrolment here
        assertThat(call("POST", "/api/cohorts/" + a1.getPublicId() + "/enrollments/" + student.getPublicId() + "/move",
                Map.of("toCohortPublicId", a2.getPublicId()), tokenIn(owner, inst)).status()).isEqualTo(200);
        // A cohort at another institution alongside this one isn't "another cohort here".
        Cohort elsewhere = named(other, unique("Elsewhere"));
        member(student, other, Role.STUDENT);
        enrollmentService.enroll(student, elsewhere);
        Thread.sleep(600);
        assertThat(alerts()).isEmpty();
        assertThat(auditRows()).isZero();
    }

    @Test
    void aRepeatedJoinSendsOneAlert() throws Exception {
        assertThat(join(a1).status()).isEqualTo(200);
        assertThat(join(a2).status()).isEqualTo(200);
        assertThat(join(a2).status()).isEqualTo(400);
        awaitAlerts(5);
        assertThat(alerts()).hasSize(5);
        assertThat(auditRows()).isEqualTo(1);
    }

    @Test
    void aDoubleClickedJoinSendsOneAlert() throws Exception {
        assertThat(join(a1).status()).isEqualTo(200);
        String code = codeFor(a2);
        String t = tokenIn(student, inst);
        var j1 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", code), t));
        var j2 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", code), t));
        assertThat(List.of(j1.get().status(), j2.get().status())).containsExactlyInAnyOrder(200, 400);
        awaitAlerts(5);
        assertThat(alerts()).hasSize(5);
        assertThat(auditRows()).isEqualTo(1);
    }

    @Test
    void reactivatingAnEndedEnrolmentCountsAsANewOne() throws Exception {
        enrollmentService.enroll(student, a1);
        enrollmentService.enroll(student, a2);
        awaitAlerts(5);
        // Move B → C (no alert), then add B back: B is now alongside A and C.
        assertThat(call("POST", "/api/cohorts/" + a2.getPublicId() + "/enrollments/" + student.getPublicId() + "/move",
                Map.of("toCohortPublicId", a3.getPublicId()), tokenIn(owner, inst)).status()).isEqualTo(200);
        assertThat(call("POST", "/api/cohorts/" + a2.getPublicId() + "/enrollments",
                Map.of("studentPublicId", student.getPublicId()), tokenIn(coOwner, inst)).status()).isEqualTo(200);
        awaitAlerts(5 + 5);
        assertThat(auditRows()).isEqualTo(2);
        // The second alert names both cohorts already held, and now reaches C's holder too.
        assertThat(alerts()).filteredOn(r -> ((Number) r.get("recipient_id")).longValue() == scopedA3.getId())
                .singleElement().satisfies(r -> assertThat(r.get("body"))
                        .isEqualTo(student.getFullName() + " is now in " + a2.getName() + " as well as "
                                + a1.getName() + " and " + a3.getName() + "."));
    }
}
