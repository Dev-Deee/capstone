package com.dayo.capstone.cadence.cohort.service;

import com.dayo.capstone.cadence.notification.model.NotificationType;
import java.util.UUID;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.common.tenant.TenantContext;
import com.dayo.capstone.cadence.common.event.StudentAddedToAnotherCohortEvent;
import com.dayo.capstone.cadence.institution.repository.MembershipRepository;
import com.dayo.capstone.cadence.admin.service.AdminPermissionService;
import com.dayo.capstone.cadence.assignment.enums.AssignmentStatus;
import com.dayo.capstone.cadence.assignment.model.Assignment;
import com.dayo.capstone.cadence.assignment.model.Submission;
import com.dayo.capstone.cadence.assignment.repository.AssignmentRepository;
import com.dayo.capstone.cadence.assignment.repository.SubmissionRepository;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import com.dayo.capstone.cadence.common.event.DomainEvents;
import com.dayo.capstone.cadence.common.event.StudentCohortChangedEvent;

@Slf4j
@Service
@RequiredArgsConstructor
public class CohortEnrollmentService {

    private final CohortEnrollmentRepository cohortEnrollmentRepository;
    private final AssignmentRepository assignmentRepository;
    private final SubmissionRepository submissionRepository;
    private final AdminPermissionService adminPermissionService;
    private final AuditLogService auditLogService;
    private final DomainEvents domainEvents;
    private final MembershipRepository membershipRepository;

    /**
     * The student's active enrollments in the institution this request acts in,
     * oldest first; or only {@code cohortPublicId}'s, which must be one of them.
     * A student may hold several active cohorts per institution.
     */
    @Transactional(readOnly = true)
    public List<CohortEnrollment> activeHere(User student, UUID cohortPublicId) {
        List<CohortEnrollment> mine = cohortEnrollmentRepository
                .findActiveInInstitution(student, TenantContext.institutionId());
        if (cohortPublicId != null) {
            mine = mine.stream().filter(e -> e.getCohort().getPublicId().equals(cohortPublicId)).toList();
            if (mine.isEmpty()) throw new ResourceNotFoundException("You're not enrolled in that cohort");
            return mine;
        }
        if (mine.isEmpty()) {
            throw new IllegalArgumentException("You are not enrolled in an active cohort at this institution");
        }
        return mine;
    }

    /** As {@link #enroll(User, Cohort, User)} with the student as the one making the change. */
    @Transactional
    public CohortEnrollment enroll(User student, Cohort cohort) {
        return enroll(student, cohort, student);
    }

    /**
     * Puts a student in a cohort: self-registration, invite-code join, staff
     * invites and an admin's "add to cohort". A student may hold several active
     * cohorts in one institution; (student, cohort) is unique, so the same
     * cohort twice is refused and an old, ended enrollment is reactivated (it
     * counts as a new one, from today). When the student already holds another
     * active cohort here, the institution's admins get one informational alert.
     */
    @Transactional
    public CohortEnrollment enroll(User student, Cohort cohort, User actor) {
        lockStudentIn(student, cohort);
        Optional<CohortEnrollment> row = cohortEnrollmentRepository.findByStudentAndCohort(student, cohort);
        if (row.isPresent() && row.get().isActive()) {
            throw new IllegalArgumentException(student.getId().equals(actor.getId())
                    ? "You are already enrolled in " + cohort.getName()
                    : student.getFullName() + " is already in " + cohort.getName());
        }
        List<CohortEnrollment> others = cohortEnrollmentRepository
                .findActiveInInstitution(student, cohort.getInstitution().getId());

        CohortEnrollment enrollment = row.orElseGet(() -> {
            CohortEnrollment fresh = new CohortEnrollment();
            fresh.setStudent(student);
            fresh.setCohort(cohort);
            return fresh;
        });
        enrollment.setActive(true);
        enrollment.setEnrolledAt(LocalDateTime.now());
        CohortEnrollment saved = cohortEnrollmentRepository.save(enrollment);
        backfillOpenAssignments(student, cohort);

        if (!others.isEmpty()) {
            domainEvents.publish(new StudentAddedToAnotherCohortEvent(cohort.getInstitution().getId(), actor.getId(),
                    student.getId(), student.getPublicId(), student.getFullName(),
                    cohort.getId(), cohort.getName(),
                    others.stream().map(e -> e.getCohort().getId()).toList(),
                    others.stream().map(e -> e.getCohort().getName()).toList()));
            // The alert is audited by type only: no actor, student or cohort.
            auditLogService.log(null, "SYSTEM", AuditAction.CREATE, "Notification", null, null,
                    "{\"type\":\"" + NotificationType.STUDENT_ADDED_TO_ANOTHER_COHORT + "\"}");
        }
        return saved;
    }

    // Admin "add to cohort": the student keeps any cohorts they're already in.
    // Needs MANAGE_ENROLLMENTS for the cohort (SUPER_ADMIN always may).
    @Transactional
    public CohortEnrollment addByAdmin(User student, Cohort target, User caller) {
        requireEnrollable(student, target);
        if (!caller.hasRole(Role.SUPER_ADMIN)) {
            adminPermissionService.requirePermissionForCohort(caller, Permission.MANAGE_ENROLLMENTS, target);
        }
        CohortEnrollment saved = enroll(student, target, caller);
        domainEvents.publish(new StudentCohortChangedEvent(target.getInstitution().getId(), caller.getId(),
                student.getId(), null, target.getName(), target.getPublicId()));
        auditLogService.log(caller.getPublicId(), caller.getRoles().toString(), AuditAction.UPDATE,
                "CohortEnrollment", saved.getPublicId(), null, "{\"cohort\":" + json(target.getName()) + "}");
        log.info("Student added to cohort by admin: studentPublicId={}, cohort={}, by={}",
                student.getPublicId(), target.getPublicId(), caller.getPublicId());
        return saved;
    }

    // Admin "move from cohort A to cohort B". Only those two change: A's
    // enrollment ends (history kept, PRD 18.3) and B's starts from today, so the
    // late-joiner rule keeps earlier sessions and assignments out of B's rates.
    // Any other cohort the student is in is untouched. Needs MANAGE_ENROLLMENTS
    // for both. A move never sends the several-cohorts alert.
    @Transactional
    public CohortEnrollment moveByAdmin(User student, Cohort from, Cohort to, User caller) {
        requireEnrollable(student, to);
        if (!from.getInstitution().getId().equals(to.getInstitution().getId())) {
            throw new IllegalArgumentException("Both cohorts must belong to this institution");
        }
        if (from.getId().equals(to.getId())) {
            throw new IllegalArgumentException("Choose a different cohort to move to");
        }
        if (!caller.hasRole(Role.SUPER_ADMIN)) {
            adminPermissionService.requirePermissionForCohort(caller, Permission.MANAGE_ENROLLMENTS, from);
            adminPermissionService.requirePermissionForCohort(caller, Permission.MANAGE_ENROLLMENTS, to);
        }
        lockStudentIn(student, to);
        CohortEnrollment leaving = cohortEnrollmentRepository.findByStudentAndCohort(student, from)
                .filter(CohortEnrollment::isActive)
                .orElseThrow(() -> new IllegalArgumentException(student.getFullName() + " isn't in " + from.getName()));
        Optional<CohortEnrollment> row = cohortEnrollmentRepository.findByStudentAndCohort(student, to);
        if (row.isPresent() && row.get().isActive()) {
            throw new IllegalArgumentException(student.getFullName() + " is already in " + to.getName());
        }
        leaving.setActive(false);
        cohortEnrollmentRepository.save(leaving);

        CohortEnrollment enrollment = row.orElseGet(() -> {
            CohortEnrollment fresh = new CohortEnrollment();
            fresh.setStudent(student);
            fresh.setCohort(to);
            return fresh;
        });
        enrollment.setActive(true);
        enrollment.setEnrolledAt(LocalDateTime.now());
        CohortEnrollment saved = cohortEnrollmentRepository.save(enrollment);
        backfillOpenAssignments(student, to);

        domainEvents.publish(new StudentCohortChangedEvent(to.getInstitution().getId(), caller.getId(),
                student.getId(), from.getName(), to.getName(), to.getPublicId()));
        auditLogService.log(caller.getPublicId(), caller.getRoles().toString(), AuditAction.UPDATE,
                "CohortEnrollment", saved.getPublicId(),
                "{\"cohort\":" + json(from.getName()) + "}", "{\"cohort\":" + json(to.getName()) + "}");
        log.info("Student moved by admin: studentPublicId={}, from={}, to={}, by={}",
                student.getPublicId(), from.getPublicId(), to.getPublicId(), caller.getPublicId());
        return saved;
    }

    private static void requireEnrollable(User student, Cohort target) {
        if (!student.hasRole(Role.STUDENT)) {
            throw new IllegalArgumentException("Only student accounts can be enrolled in a cohort");
        }
        if (!student.isMemberOf(target.getInstitution().getId())) {
            throw new IllegalArgumentException("Student and cohort belong to different institutions");
        }
    }

    // A student joining after assignments in this cohort were already
    // published must not be invisible to them — create a Submission for
    // every currently-OPEN assignment, mirroring what
    // AssignmentService.publish() does for students enrolled at publish time.
    // Skips ones that already exist (a student returning to a previous cohort).
    private void backfillOpenAssignments(User student, Cohort cohort) {
        List<Assignment> openAssignments = assignmentRepository
                .findByCohortAndStatus(cohort, AssignmentStatus.OPEN);

        int created = 0;
        for (Assignment assignment : openAssignments) {
            if (submissionRepository.findByAssignmentAndStudent(assignment, student).isPresent()) continue;
            Submission submission = new Submission();
            submission.setAssignment(assignment);
            submission.setStudent(student);
            submissionRepository.save(submission);
            created++;
        }

        if (created > 0) {
            log.info("Backfilled {} submission(s) for enrolled student: userPublicId={}, cohortPublicId={}",
                    created, student.getPublicId(), cohort.getPublicId());
        }
    }

    private static String json(String v) {
        return "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // Two parallel enrollments for one student in one institution queue on the
    // membership row, so the second sees the first and is refused.
    private void lockStudentIn(User student, Cohort cohort) {
        membershipRepository.lockByUserAndInstitution(student, cohort.getInstitution());
    }
}
