package com.dayo.capstone.cadence.attendance.enums;

/** OPEN → ACKNOWLEDGED → RESOLVED; OPEN may resolve directly. Only a person resolves a flag. */
public enum AtRiskFlagStatus {
    OPEN, ACKNOWLEDGED, RESOLVED
}
