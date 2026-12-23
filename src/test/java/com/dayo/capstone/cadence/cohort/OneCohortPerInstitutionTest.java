package com.dayo.capstone.cadence.cohort;

import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.cohort.service.CohortEnrollmentService;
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

/** A student has at most one active cohort per institution, and may have one at each. */
class OneCohortPerInstitutionTest extends IntegrationTestBase {

    @Autowired CohortEnrollmentRepository enrollments;
    @Autowired CohortEnrollmentService enrollmentService;
    @Autowired com.dayo.capstone.cadence.institution.service.MembershipService membershipService;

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

    private List<CohortEnrollment> active(User student) {
        return enrollments.findAll().stream()
                .filter(e -> e.getStudent().getId().equals(student.getId()) && e.isActive()).toList();
    }

    private Long activeCohortIdIn(User student, Institution inst) {
        return enrollments.findActiveInInstitution(student, inst.getId()).map(e -> e.getCohort().getId()).orElse(null);
    }

    @Test
    void aStudentCanBeInACohortAtEachInstitutionAndSeesTheRightOneInEach() {
        twoInstitutions();
        Cohort inA = named(a, unique("Alpha Cohort"));
        Cohort inB = named(b, unique("Beta Cohort"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        assertThat(join(s, a, codeFor(inA, ownerA, a)).status()).isEqualTo(200);
        // Joining at another institution makes them a member there too, and is no longer refused.
        Resp joinB = call("POST", "/api/cohorts/join", Map.of("inviteCode", codeFor(inB, ownerB, b)), tokenIn(s, a));
        assertThat(joinB.status()).isEqualTo(200);

        assertThat(active(s)).hasSize(2);
        assertThat(get("/api/users/me", tokenIn(s, a)).text("cohortPublicId")).isEqualTo(inA.getPublicId().toString());
        assertThat(get("/api/users/me", tokenIn(s, b)).text("cohortPublicId")).isEqualTo(inB.getPublicId().toString());
        // Each institution's own attendance pages resolve their own cohort.
        assertThat(get("/api/resumption-attendance/me/summary", tokenIn(s, a)).status()).isEqualTo(200);
        assertThat(get("/api/resumption-attendance/me/summary", tokenIn(s, b)).status()).isEqualTo(200);
        // Each institution's analytics shows only its own cohort.
        Resp detailA = get("/api/admin/analytics/students/" + s.getPublicId(), tokenIn(ownerA, a));
        assertThat(detailA.text("cohortName")).isEqualTo(inA.getName());
        Resp detailB = get("/api/admin/analytics/students/" + s.getPublicId(), tokenIn(ownerB, b));
        assertThat(detailB.text("cohortName")).isEqualTo(inB.getName());
    }

    @Test
    void aSecondCohortInTheSameInstitutionIsRefusedWithoutRevealingTheOtherInstitution() {
        twoInstitutions();
        Cohort secretB = named(b, unique("Beta Secret Cohort"));
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        User s = user("student");
        member(s, b, Role.STUDENT);
        assertThat(join(s, b, codeFor(secretB, ownerB, b)).status()).isEqualTo(200);
        member(s, a, Role.STUDENT);
        assertThat(join(s, a, codeFor(a1, ownerA, a)).status()).isEqualTo(200);

        Resp second = join(s, a, codeFor(a2, ownerA, a));
        assertThat(second.status()).isEqualTo(400);
        assertThat(second.message()).contains(a1.getName())
                .doesNotContain(secretB.getName()).doesNotContain(b.getName());
        assertThat(activeCohortIdIn(s, a)).isEqualTo(a1.getId());
        assertThat(active(s)).hasSize(2);
    }

    @Test
    void anAdminMoveOrARemovalInOneInstitutionLeavesTheOtherAlone() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        assertThat(join(s, a, codeFor(a1, ownerA, a)).status()).isEqualTo(200);
        assertThat(join(s, b, codeFor(b1, ownerB, b)).status()).isEqualTo(200);

        assertThat(call("POST", "/api/cohorts/" + a2.getPublicId() + "/enrollments",
                Map.of("studentPublicId", s.getPublicId()), tokenIn(ownerA, a)).status()).isEqualTo(200);
        assertThat(activeCohortIdIn(s, a)).isEqualTo(a2.getId());
        assertThat(activeCohortIdIn(s, b)).isEqualTo(b1.getId());

        // Admin in B can't move them into A's cohort.
        assertThat(call("POST", "/api/cohorts/" + a1.getPublicId() + "/enrollments",
                Map.of("studentPublicId", s.getPublicId()), tokenIn(ownerB, b)).status()).isIn(403, 404);

        membershipService.remove(s, a, ownerA);
        assertThat(activeCohortIdIn(s, a)).isNull();
        assertThat(activeCohortIdIn(s, b)).isEqualTo(b1.getId());
    }

    @Test
    void parallelJoinsInOneInstitutionLeaveOneActiveEnrollment() throws Exception {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        String c1 = codeFor(a1, ownerA, a), c2 = codeFor(a2, ownerA, a);
        String t = tokenIn(s, a);
        var j1 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", c1), t));
        var j2 = CompletableFuture.supplyAsync(() -> call("POST", "/api/cohorts/join", Map.of("inviteCode", c2), t));
        assertThat(List.of(j1.get().status(), j2.get().status())).containsExactlyInAnyOrder(200, 400);
        assertThat(active(s)).hasSize(1);
    }

    @Test
    void enrollRefusesASecondActiveCohortInTheSameInstitutionWhateverTheCaller() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort a2 = named(a, unique("Alpha Two"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, b1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> enrollmentService.enroll(s, a2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(b1.getName());
        assertThat(active(s)).hasSize(2);
    }

    @Test
    void aStudentsOwnSubmissionsListShowsOnlyTheInstitutionTheyAreIn() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        enrollmentService.enroll(s, a1);
        enrollmentService.enroll(s, b1);
        User facA = user("facA");
        member(facA, a, Role.FACILITATOR);
        User facB = user("facB");
        member(facB, b, Role.FACILITATOR);
        var inA = extensionRequest(a1, subject(a), facA, s).getSubmission();
        var inB = extensionRequest(b1, subject(b), facB, s).getSubmission();

        Resp mineA = get("/api/submissions/mine", tokenIn(s, a));
        assertThat(mineA.status()).isEqualTo(200);
        assertThat(mineA.body().findValuesAsText("publicId")).contains(inA.getPublicId().toString())
                .doesNotContain(inB.getPublicId().toString());
        Resp mineB = get("/api/submissions/mine", tokenIn(s, b));
        assertThat(mineB.body().findValuesAsText("publicId")).contains(inB.getPublicId().toString())
                .doesNotContain(inA.getPublicId().toString());
    }

    @Test
    void anAdminPlacingAStudentHereNeverEndsTheirCohortAtAnotherInstitution() {
        twoInstitutions();
        Cohort a1 = named(a, unique("Alpha One"));
        Cohort b1 = named(b, unique("Beta One"));
        User s = user("student");
        member(s, a, Role.STUDENT);
        member(s, b, Role.STUDENT);
        assertThat(join(s, b, codeFor(b1, ownerB, b)).status()).isEqualTo(200);

        Resp placed = call("POST", "/api/cohorts/" + a1.getPublicId() + "/enrollments",
                Map.of("studentPublicId", s.getPublicId()), tokenIn(ownerA, a));
        assertThat(placed.status()).isEqualTo(200);
        assertThat(activeCohortIdIn(s, a)).isEqualTo(a1.getId());
        assertThat(activeCohortIdIn(s, b)).isEqualTo(b1.getId());
    }
}
