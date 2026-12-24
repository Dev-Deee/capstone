package com.dayo.capstone.cadence.notification.model;

/**
 * What a notification is about. Owned by the notification module; producers
 * publish domain events and never reference these.
 *
 * Wired: ATTENDANCE_OVERRIDDEN, COHORT_CHANGED, INVITE_ACCEPTED,
 * SUBMISSION_SENT_BACK, GRADES_RELEASED, COURSE_PUBLISHED, the automatic
 * nudges ASSIGNMENT_DUE_SOON, ASSIGNMENT_OVERDUE, REDO_DUE_SOON,
 * REVIEW_WAITING_DIGEST (AssignmentNudgeJob), and the messaging types
 * NEW_MESSAGE, ANNOUNCEMENT_POSTED.
 * The catalogue later stages add is in the backend README ("Notifications").
 */
public enum NotificationType {
    ATTENDANCE_OVERRIDDEN,
    COHORT_CHANGED,
    INVITE_ACCEPTED,
    SUBMISSION_SENT_BACK,
    GRADES_RELEASED,
    COURSE_PUBLISHED,
    ASSIGNMENT_DUE_SOON,
    ASSIGNMENT_OVERDUE,
    REDO_DUE_SOON,
    REVIEW_WAITING_DIGEST,
    NEW_MESSAGE,
    ANNOUNCEMENT_POSTED,
    // Admins: a student now holds another active cohort alongside one in this
    // institution. Informational; the student never gets it.
    STUDENT_ADDED_TO_ANOTHER_COHORT,
    // Reviewers: a facilitator's manual-override rate is above the review level
    // (PRD Section 6.6). Never sent to the facilitator concerned.
    OVERRIDE_REVIEW_FLAGGED,
    // Facilitators and reviewers: the nightly job found new attendance
    // patterns worth a look (PRD 12, "Attendance flagged"). One per recipient
    // per night; counts only, never student names.
    AT_RISK_FLAG_RAISED,
    // B2: to reviewers when a student raises a dispute.
    DISPUTE_RAISED,
    // B2: to the student when it's answered. The text (and email) never says the outcome.
    DISPUTE_RESOLVED
}
