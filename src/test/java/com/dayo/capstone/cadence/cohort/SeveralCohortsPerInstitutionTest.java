package com.dayo.capstone.cadence.cohort;

import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.model.ResumptionSession;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.service.TotpService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.cohort.service.CohortEnrollmentService;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Item 4b: a student may hold several active cohorts in one institution (and
 * cohorts at other institutions); (student, cohort) stays unique.
 */
class SeveralCohortsPerInstitutionTest extends IntegrationTestBase {

    @Autowired CohortEnrollmentRepository enrollments;
    @Autowired CohortEnrollmentService enrollmentService;
    @Autowired com.dayo.capstone.cadence.institution.service.MembershipService membershipService;
    @Autowired TotpService totpService;
    @Autowired AttendanceRecordRepository attendanceRecords;

    private Institution a, b;
    private User ownerA, ownerB;

    private void twoInstitutions() {
        a = institution(unique("Alpha"));
        b = institution(unique("Beta"));
        ownerA = user("ownerA");
        member(ownerA, a, Role.SUPER_ADMIN);
        ownerB = user("ownerB");
        member(ownerB, b, Role.SUPER_ADMIN);
    }

    private Cohort named(Institution inst, String name) {
        Cohort c = cohort(inst);
        c.setName(name);
        return cohortRepository.save(c);
    }

    private String codeFor(Cohort c, User owner, Institution inst) {
        Resp r = call("POST", "/api/cohorts/invite-codes", Map.of("cohortPublicId", c.getPublicId()), tokenIn(owner, inst));
        assertThat(r.status()).isIn(200, 201);
        return r.text("code");
    }

    private Resp join(User student, Institution context, String code) {
        return call("POST", "/api/cohorts/join", Map.of("inviteCode", code), tokenIn(student, context));
    }

    private Resp add(Cohort c, User student, User admin, Institution inst) {
        return call("POST", "/api/cohorts/" + c.getPublicId() + "/enrollments",
                Map.of("studentPublicId", student.getPublicId()), tokenIn(admin, inst));
    }

    private Resp move(Cohort from, Cohort to, User student, User admin, Institution inst) {
        return call("POST", "/api/cohorts/" + from.getPublicId() + "/enrollments/" + student.getPublicId() + "/move",
                Map.of("toCohortPublicId", to.getPublicId()), tokenIn(admin, inst));
    }

    private List<CohortEnrollment> active(User student) {
        return enrollments.findAll().stream()
                .filter(e -> e.getStudent().getId().equals(student.getId()) && e.isActive()).toList();
    }

    private List<Long> activeCohortIdsIn(User student, Institution inst) {
        return enrollments.findActiveInInstitution(student, inst.getId()).stream().map(e -> e.getCohort().getId()).toList();
    }

    private Session openSession(Cohort c) {
        Session s = session(c, subject(c.getInstitution()), facilitatorIn(c.getInstitution()));
        s.setCodeSecret(totpService.generateSecret());
        return sessionRepository.save(s);
    }

    private ResumptionSession openResumption(Cohort c) {
        ResumptionSession r = resumptionSession(c);
        r.setCodeSecret(totpService.generateSecret());
        return resumptionSessionRepository.save(r);
    }

    private User facilitatorIn(Institution inst) {
        User f = user("fac");
        member(f, inst, Role.FACILITATOR);
        return f;
    }

    private Resp checkIn(Session s, String token) {
        return call("POST", "/api/attendance",
                Map.of("sessionCode", totpService.currentCode(s.getCodeSecret(), TotpService.PERIOD_SECONDS)), token);
    }

    @Test
    void aStudentCanHoldTwoCohortsInOneInstitutionAndEveryViewCoversBoth() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        assertThat(join(s, a, codeFor(a1, ownerA, a)).status()).isEqualTo(200);
        assertThat(join(s, a, codeFor(a2, ownerA, a)).status()).isEqualTo(200);
        assertThat(activeCohortIdsIn(s, a)).containsExactly(a1.getId(), a2.getId());

        String t = tokenIn(s, a);
        Resp me = get("/api/users/me", t);
        assertThat(me.body().get("cohorts").findValuesAsText("name")).containsExactly(a1.getName(), a2.getName());
        assertThat(me.text("cohortPublicId")).isEqualTo(a1.getPublicId().toString());

        // Resumption: one day in each cohort; the summary covers both, or one when asked.
        ResumptionSession r1 = openResumption(a1);
        openResumption(a2);
        assertThat(call("POST", "/api/resumption-attendance",
                Map.of("resumptionCode", totpService.currentCode(r1.getCodeSecret(), TotpService.PERIOD_SECONDS)), t)
                .status()).isEqualTo(201);
        Resp all = get("/api/resumption-attendance/me/summary", t);
        assertThat(all.body().get("totalDays").asInt()).isEqualTo(2);
        assertThat(all.body().get("daysPresent").asInt()).isEqualTo(1);
        Resp onlyA2 = get("/api/resumption-attendance/me/summary?cohortPublicId=" + a2.getPublicId(), t);
        assertThat(onlyA2.body().get("totalDays").asInt()).isEqualTo(1);
        assertThat(onlyA2.body().get("daysPresent").asInt()).isZero();
        assertThat(onlyA2.text("cohortName")).isEqualTo(a2.getName());
        Resp history = get("/api/resumption-attendance/me/history", t);
        assertThat(history.body().findValuesAsText("cohortName")).containsExactlyInAnyOrder(a1.getName(), a2.getName());

        // Class sessions: a code from either cohort's session marks that session.
        Session inA2 = openSession(a2);
        assertThat(checkIn(inA2, t).status()).isEqualTo(201);
        assertThat(attendanceRecords.findBySessionAndStudent(inA2, s)).isPresent();
        Resp classes = get("/api/students/me/session-attendance-history?cohortPublicId=" + a2.getPublicId(), t);
        assertThat(classes.body().findValuesAsText("sessionPublicId")).containsExactly(inA2.getPublicId().toString());
        assertThat(classes.body().findValuesAsText("cohortName")).containsOnly(a2.getName());
        assertThat(get("/api/students/me/session-attendance-history?cohortPublicId=" + a1.getPublicId(), t)
                .body().findValuesAsText("sessionPublicId")).isEmpty();

        // The owner's analytics view shows both cohorts.
        Resp detail = get("/api/admin/analytics/students/" + s.getPublicId(), tokenIn(ownerA, a));
        assertThat(detail.body().get("cohorts").findValuesAsText("name")).containsExactly(a1.getName(), a2.getName());
    }

    @Test
    void aCodeFromACohortTheStudentIsNotInIsRefused() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort other = named(a, unique("Alpha Other"));
        Cohort inB = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, inB);

        Session notMine = openSession(other);
        assertThat(checkIn(notMine, tokenIn(s, a)).status()).isEqualTo(400);
        assertThat(attendanceRecords.findBySessionAndStudent(notMine, s)).isEmpty();
        // Their cohort at the other institution doesn't count here, and vice versa.
        Session inBSession = openSession(inB);
        assertThat(checkIn(inBSession, tokenIn(s, a)).status()).isEqualTo(400);
        assertThat(checkIn(inBSession, tokenIn(s, b)).status()).isEqualTo(201);
    }

    @Test
    void eachInstitutionSeesOnlyItsOwnCohortsAndRefusesAnotherInstitutionsCohortId() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        assertThat(join(s, a, codeFor(a1, ownerA, a)).status()).isEqualTo(200);
        assertThat(join(s, a, codeFor(a2, ownerA, a)).status()).isEqualTo(200);
        // Joining at another institution makes them a member there too.
        assertThat(call("POST", "/api/cohorts/join", Map.of("inviteCode", codeFor(b1, ownerB, b)), tokenIn(s, a))
                .status()).isEqualTo(200);
        assertThat(active(s)).hasSize(3);

        assertThat(get("/api/users/me", tokenIn(s, b)).body().get("cohorts").findValuesAsText("name"))
                .containsExactly(b1.getName());
        Resp detailB = get("/api/admin/analytics/students/" + s.getPublicId(), tokenIn(ownerB, b));
        assertThat(detailB.body().get("cohorts").findValuesAsText("name")).containsExactly(b1.getName());

        // Another institution's cohort id is a 404 here, on every student view.
        String inB = tokenIn(s, b);
        assertThat(get("/api/resumption-attendance/me/summary?cohortPublicId=" + a1.getPublicId(), inB).status()).isEqualTo(404);
        assertThat(get("/api/resumption-attendance/me/history?cohortPublicId=" + a1.getPublicId(), inB).status()).isEqualTo(404);
        assertThat(get("/api/students/me/session-attendance-history?cohortPublicId=" + a1.getPublicId(), inB).status()).isEqualTo(404);
        assertThat(get("/api/submissions/mine?cohortPublicId=" + a1.getPublicId(), inB).status()).isEqualTo(404);
    }

    @Test
    void submissionsDefaultToEveryCohortHereAndFilterToOne() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort a3 = named(a, unique("Alpha Never"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, a2);
        enrollmentService.enroll(s, b1);
        User facA = facilitatorIn(a);
        User facB = facilitatorIn(b);
        var in1 = extensionRequest(a1, subject(a), facA, s).getSubmission();
        var in2 = extensionRequest(a2, subject(a), facA, s).getSubmission();
        var inB = extensionRequest(b1, subject(b), facB, s).getSubmission();

        String t = tokenIn(s, a);
        assertThat(get("/api/submissions/mine", t).body().findValuesAsText("publicId"))
                .contains(in1.getPublicId().toString(), in2.getPublicId().toString())
                .doesNotContain(inB.getPublicId().toString());
        assertThat(get("/api/submissions/mine?cohortPublicId=" + a2.getPublicId(), t).body().findValuesAsText("publicId"))
                .contains(in2.getPublicId().toString()).doesNotContain(in1.getPublicId().toString());
        assertThat(get("/api/submissions/mine?cohortPublicId=" + a3.getPublicId(), t).status()).isEqualTo(404);
        assertThat(get("/api/submissions/mine", tokenIn(s, b)).body().findValuesAsText("publicId"))
                .contains(inB.getPublicId().toString()).doesNotContain(in1.getPublicId().toString());
    }

    @Test
    void aMoveTouchesOnlyTheNamedCohortsAndNeedsThePermissionForBoth() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort a3 = named(a, unique("Alpha Three"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, a2);
        enrollmentService.enroll(s, b1);

        // An admin with the permission for the destination only can't move them out of a1.
        User scoped = user("scoped");
        member(scoped, a, Role.ADMIN);
        grant(scoped, a, a3, Permission.MANAGE_ENROLLMENTS);
        assertThat(move(a1, a3, s, scoped, a).status()).isEqualTo(403);
        assertThat(activeCohortIdsIn(s, a)).containsExactly(a1.getId(), a2.getId());

        assertThat(move(a1, a3, s, ownerA, a).status()).isEqualTo(200);
        assertThat(activeCohortIdsIn(s, a)).containsExactlyInAnyOrder(a2.getId(), a3.getId());
        assertThat(activeCohortIdsIn(s, b)).containsExactly(b1.getId());
        assertThat(enrollments.findByStudentAndCohort(s, a1)).get().extracting(CohortEnrollment::isActive).isEqualTo(false);

        // From a cohort they've left, into one they're in, or to the same cohort: refused, nothing changes.
        assertThat(move(a1, a3, s, ownerA, a).status()).isEqualTo(400);
        assertThat(move(a2, a3, s, ownerA, a).status()).isEqualTo(400);
        assertThat(move(a2, a2, s, ownerA, a).status()).isEqualTo(400);
        // Another institution's admin can't move them here, nor name this institution's cohorts.
        assertThat(move(a2, a1, s, ownerB, b).status()).isIn(403, 404);
        assertThat(activeCohortIdsIn(s, a)).containsExactlyInAnyOrder(a2.getId(), a3.getId());
    }

    @Test
    void anAdminAddKeepsOtherCohortsRefusesTheSameCohortAndReactivatesAnEndedOne() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        assertThat(join(s, b, codeFor(b1, ownerB, b)).status()).isEqualTo(200);

        assertThat(add(a1, s, ownerA, a).status()).isEqualTo(200);
        assertThat(add(a2, s, ownerA, a).status()).isEqualTo(200);
        assertThat(activeCohortIdsIn(s, a)).containsExactly(a1.getId(), a2.getId());
        assertThat(activeCohortIdsIn(s, b)).containsExactly(b1.getId());
        assertThat(add(a2, s, ownerA, a).status()).isEqualTo(400);

        // Needs MANAGE_ENROLLMENTS for that cohort.
        User scoped = user("scoped");
        member(scoped, a, Role.ADMIN);
        grant(scoped, a, a1, Permission.MANAGE_ENROLLMENTS);
        Cohort a3 = named(a, unique("Alpha Three"));
        assertThat(add(a3, s, scoped, a).status()).isEqualTo(403);
        // Another institution's admin can't add them to this institution's cohort.
        assertThat(add(a3, s, ownerB, b).status()).isIn(403, 404);

        // An ended enrollment comes back as the same row (unique (student, cohort)).
        Long rowId = enrollments.findByStudentAndCohort(s, a1).orElseThrow().getId();
        assertThat(move(a1, a3, s, ownerA, a).status()).isEqualTo(200);
        assertThat(add(a1, s, ownerA, a).status()).isEqualTo(200);
        assertThat(enrollments.findByStudentAndCohort(s, a1).orElseThrow())
                .extracting(CohortEnrollment::getId, CohortEnrollment::isActive).containsExactly(rowId, true);
        assertThat(activeCohortIdsIn(s, a)).containsExactlyInAnyOrder(a1.getId(), a2.getId(), a3.getId());
    }

    @Test
    void concurrentJoinsToTheSameCohortLeaveOneEnrollment() throws Exception {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        String code = codeFor(a1, ownerA, a);
        String t = tokenIn(s, a);
        var j1 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", code), t));
        var j2 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", code), t));
        assertThat(List.of(j1.get().status(), j2.get().status())).containsExactlyInAnyOrder(200, 400);
        assertThat(active(s)).hasSize(1);
    }

    @Test
    void concurrentJoinsToTwoCohortsHereBothSucceed() throws Exception {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        String c1 = codeFor(a1, ownerA, a), c2 = codeFor(a2, ownerA, a);
        String t = tokenIn(s, a);
        var j1 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", c1), t));
        var j2 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", c2), t));
        assertThat(List.of(j1.get().status(), j2.get().status())).containsExactly(200, 200);
        assertThat(active(s)).hasSize(2);
    }

    @Test
    void enrollRefusesTheSameCohortTwiceButAllowsAnotherWhateverTheCaller() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, b1);
        assertThatThrownBy(() -> enrollmentService.enroll(s, a1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(a1.getName()).hasMessageNotContaining(b1.getName());
        enrollmentService.enroll(s, a2);
        assertThat(active(s)).hasSize(3);
    }

    @Test
    void joiningByCodeStillRefusesAnEndedEnrollmentInThatCohort() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        assertThat(move(a1, a2, s, ownerA, a).status()).isEqualTo(200);
        Resp back = join(s, a, codeFor(a1, ownerA, a));
        assertThat(back.status()).isEqualTo(400);
        assertThat(back.message()).contains("Ask an admin");
        assertThat(activeCohortIdsIn(s, a)).containsExactly(a2.getId());
    }

    @Test
    void removingAStudentFromAnInstitutionEndsEveryCohortThereAndNoneElsewhere() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, a2);
        enrollmentService.enroll(s, b1);
        membershipService.remove(s, a, ownerA);
        assertThat(activeCohortIdsIn(s, a)).isEmpty();
        assertThat(activeCohortIdsIn(s, b)).containsExactly(b1.getId());
    }

    @Test
    void aFacilitatorOfEitherCohortTeachesTheStudent() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, a2);
        User fac = facilitatorIn(a);
        com.dayo.capstone.cadence.cohort.model.FacilitatorCohort fc = new com.dayo.capstone.cadence.cohort.model.FacilitatorCohort();
        fc.setFacilitator(fac);
        fc.setCohort(a2);
        fc.setSubject(subject(a));
        fc.setAssignedAt(java.time.LocalDateTime.now());
        facilitatorCohorts.save(fc);
        User stranger = facilitatorIn(a);
        // Activate/deactivate is open to a facilitator for students they teach (any of their cohorts).
        assertThat(call("PATCH", "/api/users/" + s.getPublicId() + "/deactivate", null, tokenIn(stranger, a)).status()).isEqualTo(403);
        assertThat(call("PATCH", "/api/users/" + s.getPublicId() + "/deactivate", null, tokenIn(fac, a)).status()).isEqualTo(200);
        assertThat(call("PATCH", "/api/users/" + s.getPublicId() + "/activate", null, tokenIn(fac, a)).status()).isEqualTo(200);
    }

    @Test
    void aCohortScopedAnalyticsViewerSeesOnlyTheirCohortOfTheStudents() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort a3 = named(a, unique("Alpha Three"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, a2);
        Session inA1 = openSession(a1);
        Session inA2 = openSession(a2);

        User viewer = user("viewer");
        member(viewer, a, Role.ADMIN);
        grant(viewer, a, a2, Permission.VIEW_INSTITUTION_ANALYTICS);
        Resp mine = get("/api/admin/analytics/students/" + s.getPublicId(), tokenIn(viewer, a));
        assertThat(mine.status()).isEqualTo(200);
        assertThat(mine.body().get("cohorts").findValuesAsText("name")).containsExactly(a2.getName());
        assertThat(mine.body().get("classes").findValuesAsText("sessionPublicId"))
                .contains(inA2.getPublicId().toString()).doesNotContain(inA1.getPublicId().toString());
        // Asking for the other cohort by id shows nothing of it.
        assertThat(get("/api/admin/analytics/students/" + s.getPublicId() + "?cohortPublicId=" + a1.getPublicId(),
                tokenIn(viewer, a)).status()).isEqualTo(403);

        // A grant for a cohort the student isn't in sees nothing.
        User elsewhere = user("elsewhere");
        member(elsewhere, a, Role.ADMIN);
        grant(elsewhere, a, a3, Permission.VIEW_INSTITUTION_ANALYTICS);
        assertThat(get("/api/admin/analytics/students/" + s.getPublicId(), tokenIn(elsewhere, a)).status()).isEqualTo(403);
    }

    @Autowired com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository facilitatorCohorts;
}
