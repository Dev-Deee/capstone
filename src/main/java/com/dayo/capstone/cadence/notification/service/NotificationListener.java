package com.dayo.capstone.cadence.notification.service;

import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.common.event.StudentAddedToAnotherCohortEvent;
import com.dayo.capstone.cadence.common.event.OverrideReviewFlaggedEvent;
import com.dayo.capstone.cadence.common.event.AttendanceFlaggedEvent;
import com.dayo.capstone.cadence.common.event.AnnouncementPostedEvent;
import com.dayo.capstone.cadence.common.event.AssignmentDueSoonEvent;
import com.dayo.capstone.cadence.common.event.AssignmentOverdueEvent;
import com.dayo.capstone.cadence.common.event.AttendanceOverriddenEvent;
import com.dayo.capstone.cadence.common.event.NewMessageEvent;
import com.dayo.capstone.cadence.common.event.CoursePublishedEvent;
import com.dayo.capstone.cadence.common.event.GradesReleasedEvent;
import com.dayo.capstone.cadence.common.event.SubmissionSentBackEvent;
import com.dayo.capstone.cadence.common.event.DomainEvent;
import com.dayo.capstone.cadence.common.event.InviteAcceptedEvent;
import com.dayo.capstone.cadence.common.event.RedoDueSoonEvent;
import com.dayo.capstone.cadence.common.event.ReviewsWaitingDigestEvent;
import com.dayo.capstone.cadence.common.event.StudentCohortChangedEvent;
import com.dayo.capstone.cadence.notification.model.NotificationType;
import com.dayo.capstone.cadence.notification.service.NotificationService.Draft;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Supplier;

/**
 * Domain events → in-app notifications. Each handler runs after the
 * producer's transaction commits (a rolled-back change emits nothing) and on
 * the event executor, so it can neither slow nor roll back the producer.
 * Failures are logged at ERROR here and go no further.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationListener {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm");

    private final NotificationService notifications;
    private final com.dayo.capstone.cadence.institution.repository.MembershipRepository membershipRepository;
    private final com.dayo.capstone.cadence.admin.repository.UserAdminRoleAssignmentRepository adminGrants;

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(AttendanceOverriddenEvent e) {
        handle(e, () -> List.of(new Draft(
                e.studentId(), NotificationType.ATTENDANCE_OVERRIDDEN,
                "Attendance updated",
                "Your attendance for " + e.what() + " on " + e.date().format(DAY)
                        + " was set to " + label(e.status()) + ".",
                "/dashboard/student/learning?tab=attendance", null)));
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(StudentCohortChangedEvent e) {
        handle(e, () -> List.of(new Draft(
                e.studentId(), NotificationType.COHORT_CHANGED,
                e.fromCohortName() == null ? "You've joined " + e.toCohortName() : "You've moved to " + e.toCohortName(),
                e.fromCohortName() == null
                        ? "You're now enrolled in " + e.toCohortName() + "."
                        : "You've been moved from " + e.fromCohortName() + " to " + e.toCohortName()
                          + ". Your attendance and work in " + e.fromCohortName() + " are kept.",
                "/dashboard/student", null)));
    }

    // To the institution's owners and anyone with MANAGE_COHORTS for either cohort
    // (a cohort-scoped grant only when it's one of these). The student is left
    // out; deliver() drops the actor and anyone suspended or deleted.
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(StudentAddedToAnotherCohortEvent e) {
        handle(e, () -> {
            List<Long> cohortIds = new java.util.ArrayList<>(e.otherCohortIds());
            cohortIds.add(e.cohortId());
            java.util.Set<Long> to = new java.util.LinkedHashSet<>(
                    membershipRepository.findActiveUserIdsWithRole(e.institutionId(), Role.SUPER_ADMIN));
            to.addAll(adminGrants.findHoldersForCohorts(e.institutionId(), Permission.MANAGE_COHORTS, cohortIds));
            to.remove(e.studentId());
            String others = String.join(" and ", e.otherCohortNames());
            return to.stream().map(id -> new Draft(
                    id, NotificationType.STUDENT_ADDED_TO_ANOTHER_COHORT,
                    e.studentName() + " joined " + e.cohortName(),
                    e.studentName() + " is now in " + e.cohortName() + " as well as " + others + ".",
                    notifications.personRoute(id, e.institutionId(), e.studentPublicId()), e.studentPublicId()))
                    .toList();
        });
    }

    // PRD 6.6: neutral wording, no figures (each reviewer's cohort scope is applied
    // on the flag screen). The facilitator concerned is never a recipient.
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(OverrideReviewFlaggedEvent e) {
        handle(e, () -> e.recipientIds().stream().map(id -> new Draft(
                id, NotificationType.OVERRIDE_REVIEW_FLAGGED,
                "Attendance overrides to review",
                e.facilitatorName() + "'s share of manual attendance overrides over the last " + e.windowDays()
                        + " days is above the review level. Open the flag to see the figures.",
                notifications.overrideReviewRoute(id, e.institutionId(), e.flagPublicId()), e.flagPublicId()))
                .toList());
    }

    // PRD 12 "Attendance flagged": one notification per recipient per night,
    // with counts and cohort names only. Neutral wording (PRD 6.6).
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(AttendanceFlaggedEvent e) {
        handle(e, () -> e.summaries().entrySet().stream().map(entry -> {
            AttendanceFlaggedEvent.Summary s = entry.getValue();
            String who = s.students() == 1 ? "1 student" : s.students() + " students";
            return new Draft(entry.getKey(), NotificationType.AT_RISK_FLAG_RAISED,
                    "Attendance patterns worth a look",
                    who + " in " + String.join(", ", s.cohortNames()) + (s.students() == 1 ? " has" : " have")
                            + " a new attendance pattern worth a look. Open the list to see who and why.",
                    notifications.atRiskRoute(entry.getKey(), e.institutionId()), null);
        }).toList());
    }

    // B2: neutral wording; the student's reason stays on the dispute page.
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(com.dayo.capstone.cadence.common.event.DisputeRaisedEvent e) {
        handle(e, () -> e.recipientIds().stream().map(id -> new Draft(
                id, NotificationType.DISPUTE_RAISED,
                "A student has asked about a record",
                e.studentName() + " has asked about " + disputeWhat(e.kind(), e.what(), e.date()) + ".",
                notifications.disputeRoute(id, e.institutionId(), e.disputePublicId()), e.disputePublicId()))
                .toList());
    }

    // B2: says only that it was answered, never the outcome. DISPUTE_RESOLVED
    // is an email type by default, and the email is this same title and text.
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(com.dayo.capstone.cadence.common.event.DisputeResolvedEvent e) {
        handle(e, () -> List.of(new Draft(
                e.studentId(), NotificationType.DISPUTE_RESOLVED,
                "Your question has been answered",
                "Your question about " + disputeWhat(e.kind(), e.what(), e.date())
                        + " has been answered. Sign in to Cadence to see the answer.",
                "/dashboard/student/questions/" + e.disputePublicId(), e.disputePublicId())));
    }

    private static String disputeWhat(String kind, String what, java.time.LocalDate date) {
        return switch (kind) {
            case "CLASS_ATTENDANCE" -> "attendance for " + what + " on " + date.format(DAY);
            case "DAILY_CHECK_IN" -> "the daily check-in on " + date.format(DAY);
            default -> "the grade for " + what;
        };
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(InviteAcceptedEvent e) {
        if (e.inviterId() == null) return;
        handle(e, () -> List.of(new Draft(
                e.inviterId(), NotificationType.INVITE_ACCEPTED,
                e.memberName() + " joined",
                e.memberName() + " accepted your invite and joined as " + roleLabel(e.role()) + ".",
                notifications.personRoute(e.inviterId(), e.institutionId(), e.memberPublicId()), e.memberPublicId())));
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(SubmissionSentBackEvent e) {
        handle(e, () -> List.of(new Draft(
                e.studentId(), NotificationType.SUBMISSION_SENT_BACK,
                "Redo requested: " + e.assignmentTitle(),
                "Your facilitator sent back your work on " + e.assignmentTitle()
                        + (e.redoDueAt() != null ? " to redo by " + e.redoDueAt().format(DAY_TIME) : "")
                        + ". Their comments are on the assignment.",
                "/dashboard/student/learning?tab=assignments", null)));
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(GradesReleasedEvent e) {
        handle(e, () -> e.studentIds().stream().map(id -> new Draft(
                id, NotificationType.GRADES_RELEASED,
                "Grade released: " + e.assignmentTitle(),
                "Your grade and feedback on " + e.assignmentTitle() + " are ready.",
                "/dashboard/student/learning?tab=assignments", null)).toList());
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(CoursePublishedEvent e) {
        handle(e, () -> e.studentIds().stream().map(id -> new Draft(
                id, NotificationType.COURSE_PUBLISHED,
                "New course: " + e.courseTitle(),
                e.courseTitle() + " is now available in your materials.",
                "/dashboard/student/learning?tab=materials", e.coursePublicId())).toList());
    }

    // ── Automatic nudges (AssignmentNudgeJob) ──────────────────────────────

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(AssignmentDueSoonEvent e) {
        handle(e, () -> e.studentIds().stream().map(id -> new Draft(
                id, NotificationType.ASSIGNMENT_DUE_SOON,
                "Due soon: " + e.assignmentTitle(),
                e.assignmentTitle() + " is due " + e.deadline().format(DAY_TIME)
                        + " and you haven't handed anything in yet.",
                "/dashboard/student/learning?tab=assignments&show=due", e.assignmentPublicId())).toList());
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(AssignmentOverdueEvent e) {
        handle(e, () -> e.studentIds().stream().map(id -> new Draft(
                id, NotificationType.ASSIGNMENT_OVERDUE,
                "Overdue: " + e.assignmentTitle(),
                "The deadline for " + e.assignmentTitle() + " was " + e.deadline().format(DAY_TIME)
                        + " and nothing has been handed in. The assignment is still open: "
                        + "if you need more time, ask your facilitator for an extension.",
                "/dashboard/student/learning?tab=assignments&show=missed", e.assignmentPublicId())).toList());
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(RedoDueSoonEvent e) {
        handle(e, () -> List.of(new Draft(
                e.studentId(), NotificationType.REDO_DUE_SOON,
                "Redo due soon: " + e.assignmentTitle(),
                "Your redo of " + e.assignmentTitle() + " is due " + e.redoDueAt().format(DAY_TIME)
                        + ". Hand it in again before then.",
                "/dashboard/student/learning?tab=assignments&show=redo", e.assignmentPublicId())));
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ReviewsWaitingDigestEvent e) {
        String work = e.submissions() + (e.submissions() == 1 ? " submission" : " submissions");
        handle(e, () -> List.of(new Draft(
                e.facilitatorId(), NotificationType.REVIEW_WAITING_DIGEST,
                work + " waiting for review",
                work + " waiting for your review across " + e.assignments()
                        + (e.assignments() == 1 ? " assignment." : " assignments."),
                "/dashboard/facilitator", null)));
    }

    // Collapsed per conversation: while the recipient still has an unread
    // "new message" notification for it, further messages add nothing.
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(NewMessageEvent e) {
        handle(e, () -> notifications.hasUnread(e.recipientId(), e.institutionId(), NotificationType.NEW_MESSAGE, e.conversationPublicId())
                ? List.of()
                : List.of(new Draft(
                        e.recipientId(), NotificationType.NEW_MESSAGE,
                        "New message from " + e.senderName(),
                        e.preview(),
                        "/dashboard/messages?c=" + e.conversationPublicId(), e.conversationPublicId())));
    }

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(AnnouncementPostedEvent e) {
        handle(e, () -> e.studentIds().stream().map(id -> new Draft(
                id, NotificationType.ANNOUNCEMENT_POSTED,
                "Announcement: " + e.title(),
                e.authorName() + " posted an announcement to your cohort.",
                "/dashboard/messages?tab=announcements", e.announcementPublicId())).toList());
    }

    private void handle(DomainEvent event, Supplier<List<Draft>> drafts) {
        try {
            notifications.deliver(event, drafts.get());
        } catch (Exception ex) {
            log.error("Notification listener failed: event={}, eventId={}, institutionId={}",
                    event.getClass().getSimpleName(), event.eventId(), event.institutionId(), ex);
        }
    }

    private static String label(String status) {
        return switch (status) {
            case "PRESENT" -> "Present";
            case "LATE" -> "Late";
            case "ABSENT" -> "Absent";
            default -> status;
        };
    }

    private static String roleLabel(String role) {
        return switch (role) {
            case "STUDENT" -> "a student";
            case "FACILITATOR" -> "a facilitator";
            case "ADMIN" -> "an admin";
            case "SUPER_ADMIN" -> "a super admin";
            default -> role.toLowerCase();
        };
    }
}
