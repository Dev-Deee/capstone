package com.dayo.capstone.cadence.attendance.strategy;

import com.dayo.capstone.cadence.attendance.model.Session;

/**
 * PRD Section 6.1 — strategy pattern for verification. The session code is
 * the credential (SessionCodeStrategy). The QR is routing only: Session.qrToken
 * deep-links the student to the right session's page and verifies nothing
 * (PRD 6.1 and docs/architecture-decisions.md), so there is no QR or combined
 * strategy to add. Any future check (for example GPS, PRD 6.2-6.5, deferred)
 * would implement this interface without changing AttendanceRecordService.
 */
public interface AttendanceVerificationStrategy {
    boolean verify(Session session, String submittedValue);
}