package com.dayo.capstone.cadence.attendance.enums;

/**
 * PRD Sections 4.1, 13.3 and 14: the rule-based attendance patterns B1 detects.
 * Subject-level patterns carry a subject; cohort-wide ones don't.
 */
public enum AtRiskFlagType {
    /** One subject: attended under the minimum rate over the window. */
    LOW_ATTENDANCE,
    /** One subject: missed the last few eligible sessions in a row. */
    CONSECUTIVE_ABSENCES,
    /** Cohort-wide: a roll-up of subject flags (never a blend of raw numbers, PRD 13.3). */
    SEVERAL_SUBJECTS,
    /** Cohort-wide: daily resumption check-ins under the minimum rate. */
    LOW_DAILY_CHECK_IN;

    public boolean cohortWide() {
        return this == SEVERAL_SUBJECTS || this == LOW_DAILY_CHECK_IN;
    }
}
