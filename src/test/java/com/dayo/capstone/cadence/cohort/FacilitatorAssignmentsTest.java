package com.dayo.capstone.cadence.cohort;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.repository.AuditLogRepository;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.service.CohortEnrollmentService;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FacilitatorAssignmentsTest extends IntegrationTestBase {

    @Autowired CohortEnrollmentService enrollmentService;
    @Autowired AuditLogRepository auditLogs;

    private Institution inst;
    private User owner, facilitator, student;
    private Cohort cohort;
    private Subject subject;

    private void school() {
        inst = institution(unique("Assign"));
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        facilitator = user("fac");
        member(facilitator, inst, Role.FACILITATOR);
        student = user("stu");
        member(student, inst, Role.STUDENT);
        cohort = cohort(inst);
        subject = subject(inst);
        enrollmentService.enroll(student, cohort);
    }

    private Resp assign(User fac, Cohort c, Subject s, String token) {
        return call("POST", "/api/facilitator-cohorts", Map.of(
                "facilitatorPublicId", fac.getPublicId().toString(),
                "cohortPublicId", c.getPublicId().toString(),
                "subjectPublicId", s.getPublicId().toString()), token);
    }

    private String assignmentId(User fac, Cohort c, Subject s) {
        Resp r = assign(fac, c, s, tokenIn(owner, c.getInstitution()));
        assertThat(r.status()).isEqualTo(201);
        return r.text("publicId");
    }

    private List<String> listed(String token, String query) {
        Resp r = get("/api/facilitator-cohorts" + query, token);
        assertThat(r.status()).as(r.toString()).isEqualTo(200);
        return r.body().findValuesAsText("publicId");
    }

    private Map<String, Object> newAssignment() {
        Map<String, Object> m = new HashMap<>();
        m.put("cohortPublicId", cohort.getPublicId().toString());
        m.put("subjectPublicId", subject.getPublicId().toString());
        m.put("title", unique("Essay"));
        m.put("deadline", LocalDateTime.now().plusDays(3).withNano(0).toString());
        return m;
    }

    private Map<String, Object> newCourse() {
        Map<String, Object> m = new HashMap<>();
        m.put("title", unique("Course"));
        m.put("subjectPublicId", subject.getPublicId().toString());
        m.put("allStudents", false);
        m.put("cohortPublicIds", List.of(cohort.getPublicId().toString()));
        return m;
    }

    private Map<String, Object> openSession() {
        return Map.of("cohortPublicId", cohort.getPublicId().toString(),
                "subjectPublicId", subject.getPublicId().toString(), "expiryMinutes", 10);
    }

    private Map<String, Object> announcement() {
        return Map.of("title", unique("Notice"), "body", "Details",
                "cohortPublicIds", List.of(cohort.getPublicId().toString()));
    }

    // Every path that reads an assignment stops honouring it once it's removed.
    @Test
    void removingAnAssignmentEndsEverythingItGranted() {
        school();
        String id = assignmentId(facilitator, cohort, subject);
        String t = tokenIn(facilitator, inst);

        assertThat(get("/api/facilitator-cohorts/me", t).body()).hasSize(1);
        assertThat(call("POST", "/api/assignments", newAssignment(), t).status()).isBetween(200, 299);
        assertThat(call("POST", "/api/courses", newCourse(), t).status()).isBetween(200, 299);
        assertThat(call("POST", "/api/announcements", announcement(), t).status()).isBetween(200, 299);
        assertThat(call("POST", "/api/conversations", Map.of("userPublicId", student.getPublicId().toString()), t)
                .status()).isBetween(200, 299);
        Resp before = get("/api/facilitator/analytics?cohortPublicId=" + cohort.getPublicId() + "&days=7", t);
        assertThat(before.status()).as(before.toString()).isEqualTo(200);
        assertThat(call("POST", "/api/sessions", openSession(), t).status()).isBetween(200, 299);
        assertThat(get("/api/users/my-students", t).body().findValuesAsText("publicId"))
                .contains(student.getPublicId().toString());
        assertThat(call("PATCH", "/api/users/" + student.getPublicId() + "/deactivate", null, t).status()).isEqualTo(200);
        assertThat(call("PATCH", "/api/users/" + student.getPublicId() + "/activate", null, t).status()).isEqualTo(200);

        assertThat(call("DELETE", "/api/facilitator-cohorts/" + id, null, tokenIn(owner, inst)).status()).isEqualTo(204);

        assertThat(get("/api/facilitator-cohorts/me", t).body()).isEmpty();
        assertThat(call("POST", "/api/sessions", openSession(), t).status()).isGreaterThanOrEqualTo(400);
        assertThat(call("POST", "/api/assignments", newAssignment(), t).status()).isGreaterThanOrEqualTo(400);
        assertThat(call("POST", "/api/courses", newCourse(), t).status()).isGreaterThanOrEqualTo(400);
        assertThat(call("POST", "/api/announcements", announcement(), t).status()).isGreaterThanOrEqualTo(400);
        User other = user("stu2");
        member(other, inst, Role.STUDENT);
        enrollmentService.enroll(other, cohort);
        assertThat(call("POST", "/api/conversations", Map.of("userPublicId", other.getPublicId().toString()), t)
                .status()).isGreaterThanOrEqualTo(400);
        Resp after = get("/api/facilitator/analytics?cohortPublicId=" + cohort.getPublicId() + "&days=7", t);
        assertThat(after.status()).as(after.toString()).isEqualTo(403); // "You don't teach this cohort"
        assertThat(get("/api/users/my-students", t).body()).isEmpty();
        assertThat(call("PATCH", "/api/users/" + student.getPublicId() + "/deactivate", null, t).status()).isEqualTo(403);
        assertThat(get("/api/facilitator-cohorts", tokenIn(owner, inst)).body()).isEmpty();
    }

    @Test
    void theListIsScopedToTheInstitutionAndToACohortScopedGrant() {
        school();
        Cohort other = cohort(inst);
        String inFirst = assignmentId(facilitator, cohort, subject);
        String inOther = assignmentId(facilitator, other, subject);

        Institution elsewhere = institution(unique("Elsewhere"));
        User ownerElsewhere = user("ownerE");
        member(ownerElsewhere, elsewhere, Role.SUPER_ADMIN);
        User facElsewhere = user("facE");
        member(facElsewhere, elsewhere, Role.FACILITATOR);
        String foreign = assign(facElsewhere, cohort(elsewhere), subject(elsewhere), tokenIn(ownerElsewhere, elsewhere))
                .text("publicId");

        assertThat(listed(tokenIn(owner, inst), "")).containsExactlyInAnyOrder(inFirst, inOther).doesNotContain(foreign);
        assertThat(listed(tokenIn(owner, inst), "?cohortPublicId=" + other.getPublicId())).containsExactly(inOther);

        User scoped = user("scoped");
        member(scoped, inst, Role.ADMIN);
        grant(scoped, inst, cohort, Permission.MANAGE_FACILITATOR_ASSIGNMENTS);
        String st = tokenIn(scoped, inst);
        assertThat(listed(st, "")).containsExactly(inFirst);
        assertThat(listed(st, "?cohortPublicId=" + other.getPublicId())).isEmpty();
        assertThat(call("DELETE", "/api/facilitator-cohorts/" + inOther, null, st).status()).isEqualTo(403);

        User wide = user("wide");
        member(wide, inst, Role.ADMIN);
        grant(wide, inst, Permission.MANAGE_FACILITATOR_ASSIGNMENTS);
        assertThat(listed(tokenIn(wide, inst), "")).containsExactlyInAnyOrder(inFirst, inOther);

        User none = user("none");
        member(none, inst, Role.ADMIN);
        grant(none, inst, Permission.VIEW_INSTITUTION_ANALYTICS);
        assertThat(get("/api/facilitator-cohorts", tokenIn(none, inst)).status()).isEqualTo(403);
        assertThat(get("/api/facilitator-cohorts", tokenIn(facilitator, inst)).status()).isEqualTo(403);

        // Another institution's assignment can't be removed from here.
        assertThat(call("DELETE", "/api/facilitator-cohorts/" + foreign, null, tokenIn(owner, inst)).status()).isEqualTo(404);
    }

    @Test
    void anEmptyInstitutionListsNothing() {
        Institution fresh = institution(unique("Empty"));
        User o = user("o");
        member(o, fresh, Role.SUPER_ADMIN);
        assertThat(listed(tokenIn(o, fresh), "")).isEmpty();
    }

    @Test
    void aSuspendedFacilitatorIsStillListedAndMarked() {
        school();
        String id = assignmentId(facilitator, cohort, subject);
        var m = membershipRepository.findByUserAndInstitution(facilitator, inst).orElseThrow();
        m.setActive(false);
        membershipRepository.save(m);

        Resp r = get("/api/facilitator-cohorts", tokenIn(owner, inst));
        assertThat(r.body()).singleElement().satisfies(row -> {
            assertThat(row.get("publicId").asText()).isEqualTo(id);
            assertThat(row.get("facilitatorActive").asBoolean()).isFalse();
            assertThat(row.get("facilitatorName").asText()).isEqualTo(facilitator.getFullName());
            assertThat(row.get("cohortName").asText()).isEqualTo(cohort.getName());
            assertThat(row.get("subjectName").asText()).isEqualTo(subject.getName());
        });
    }

    @Test
    void removingTwiceIsANoOpAndAssigningAgainReactivatesTheSameRow() {
        school();
        String id = assignmentId(facilitator, cohort, subject);
        String ot = tokenIn(owner, inst);
        assertThat(call("DELETE", "/api/facilitator-cohorts/" + id, null, ot).status()).isEqualTo(204);
        assertThat(call("DELETE", "/api/facilitator-cohorts/" + id, null, ot).status()).isEqualTo(204);
        assertThat(auditLogs.findAll().stream()
                .filter(a -> a.getAction() == AuditAction.DELETE && id.equals(a.getEntityPublicId())).count()).isEqualTo(1);

        // The 3-way unique (facilitator, cohort, subject) row comes back, not a duplicate.
        Resp again = assign(facilitator, cohort, subject, ot);
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("publicId")).isEqualTo(id);
        assertThat(listed(ot, "")).containsExactly(id);
        assertThat(assign(facilitator, cohort, subject, ot).status()).isEqualTo(400);
    }

    @Test
    void aFacilitatorsOwnListShowsOnlyTheInstitutionTheyAreIn() {
        school();
        String here = assignmentId(facilitator, cohort, subject);
        Institution second = institution(unique("Second"));
        User owner2 = user("owner2");
        member(owner2, second, Role.SUPER_ADMIN);
        member(facilitator, second, Role.FACILITATOR);
        String there = assign(facilitator, cohort(second), subject(second), tokenIn(owner2, second)).text("publicId");

        assertThat(listed(tokenIn(facilitator, inst), "/me")).containsExactly(here);
        assertThat(listed(tokenIn(facilitator, second), "/me")).containsExactly(there);
        // The roster too: this institution's students only.
        assertThat(get("/api/users/my-students", tokenIn(facilitator, second)).body().findValuesAsText("publicId"))
                .doesNotContain(student.getPublicId().toString());
        assertThat(get("/api/users/my-students", tokenIn(facilitator, inst)).body().findValuesAsText("publicId"))
                .contains(student.getPublicId().toString());
    }
}
