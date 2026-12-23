package com.dayo.capstone.cadence.attendance.enums;

/**
 * Who a review flag was routed to (PRD Sections 6.6, 18.1), never the facilitator
 * concerned: holders of REVIEW_ATTENDANCE_OVERRIDES here; else the institution's
 * SUPER_ADMINs; else the platform admins; NONE when nobody is left.
 */
public enum OverrideFlagRoute {
    REVIEWERS, INSTITUTION_OWNERS, PLATFORM_ADMINS, NONE
}
