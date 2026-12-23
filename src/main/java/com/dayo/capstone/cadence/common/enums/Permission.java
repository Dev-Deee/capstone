package com.dayo.capstone.cadence.common.enums;

public enum Permission {
    MANAGE_COHORTS,
    MANAGE_SUBJECTS,
    MANAGE_FACILITATOR_ASSIGNMENTS,
    MANAGE_INVITE_CODES,
    MANAGE_RESUMPTION_CODES,
    VIEW_FEEDBACK,
    MANAGE_USERS,
    VIEW_INSTITUTION_ANALYTICS,
    MANAGE_ASSIGNMENTS,
    MANAGE_ENROLLMENTS,
    MANAGE_COURSES,
    // PRD Section 6.6: review facilitators' override-rate flags
    // (institution-wide, or for the cohorts the facilitator taught).
    REVIEW_ATTENDANCE_OVERRIDES
}