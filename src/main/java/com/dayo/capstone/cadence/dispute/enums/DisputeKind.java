package com.dayo.capstone.cadence.dispute.enums;

// What a dispute is about (B2). CLASS_ATTENDANCE and DAILY_CHECK_IN point at a session and the student, whether or not a record exists (absences aren't stored); GRADE points at the student's Submission.
public enum DisputeKind {
    CLASS_ATTENDANCE, DAILY_CHECK_IN, GRADE
}
