package com.dayo.capstone.cadence.assignment;

import com.dayo.capstone.cadence.assignment.enums.AssignmentStatus;
import com.dayo.capstone.cadence.assignment.model.Assignment;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Students see only published assignments of the cohort they're in. Drafts and
 * other cohorts' assignments were readable through the API before.
 */
class StudentAssignmentVisibilityTest extends IntegrationTestBase {

    @Autowired CohortEnrollmentRepository enrollmentRepository;

    private Assignment assignment(Cohort cohort, Subject subject, User facilitator, String title, AssignmentStatus status) {
        Assignment a = new Assignment();
        a.setCohort(cohort);
        a.setSubject(subject);
        a.setFacilitator(facilitator);
        a.setTitle(title);
        a.setStatus(status);
        a.setDeadline(LocalDateTime.now().plusDays(2));
        return assignmentRepository.save(a);
    }

    @Test
    void studentsSeeOnlyTheirCohortsPublishedWork() {
        Institution inst = institution("Visibility School");
        Cohort mine = cohort(inst);
        Cohort other = cohort(inst);
        Subject subject = subject(inst);
        User facilitator = user("vis-fac");
        member(facilitator, inst, Role.FACILITATOR);
        User student = user("vis-stu");
        member(student, inst, Role.STUDENT);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(student);
        e.setCohort(mine);
        e.setEnrolledAt(LocalDateTime.now());
        enrollmentRepository.save(e);

        Assignment open = assignment(mine, subject, facilitator, "Open one", AssignmentStatus.OPEN);
        Assignment draft = assignment(mine, subject, facilitator, "Secret draft", AssignmentStatus.DRAFT);
        Assignment elsewhere = assignment(other, subject, facilitator, "Other cohort", AssignmentStatus.OPEN);
        String t = login(student);

        Resp list = get("/api/assignments/cohort/" + mine.getPublicId(), t);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body().toString()).contains("Open one").doesNotContain("Secret draft");
        assertThat(get("/api/assignments/cohort/" + other.getPublicId(), t).status()).isEqualTo(404);

        assertThat(get("/api/assignments/" + open.getPublicId(), t).status()).isEqualTo(200);
        assertThat(get("/api/assignments/" + draft.getPublicId(), t).status()).isEqualTo(404);
        assertThat(get("/api/assignments/" + elsewhere.getPublicId(), t).status()).isEqualTo(404);

        // Staff still see everything, drafts included.
        String staff = login(facilitator);
        assertThat(get("/api/assignments/cohort/" + mine.getPublicId(), staff).body().toString()).contains("Secret draft");
    }
}
