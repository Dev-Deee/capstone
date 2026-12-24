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
    REVIEW_ATTENDANCE_OVERRIDES,
    // PRD Sections 13.3 and 14: see and act on at-risk attendance flags
    // (institution-wide, or for the granted cohorts), and be told of new ones.
    VIEW_AT_RISK_FLAGS,
    // B2: see, uphold and decline disputes (institution-wide, or for the
    // granted cohorts), and be told of new ones. Facilitators uphold in their
    // own subjects without it; declining needs it (or the super admin).
    MANAGE_DISPUTES
}