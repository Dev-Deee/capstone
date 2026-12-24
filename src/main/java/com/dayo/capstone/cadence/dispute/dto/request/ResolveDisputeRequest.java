package com.dayo.capstone.cadence.dispute.dto.request;

import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.dispute.enums.DisputeOutcome;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Answering a dispute (B2). The note goes to the student and is required when
 * it's not upheld. Upholding attendance takes correctedStatus (PRESENT or
 * LATE; defaults to what the student asked for). Upholding a grade takes the
 * new grade, as a regrade does: score for marks or percentage, passed for
 * pass/fail, and feedback optionally.
 */
public record ResolveDisputeRequest(
        @NotNull(message = "Choose uphold or decline") DisputeOutcome outcome,
        @Size(max = 1000, message = "Keep the note to 1,000 characters") String note,
        AttendanceStatus correctedStatus,
        BigDecimal score,
        Boolean passed,
        @Size(max = 5000, message = "Feedback can be at most 5000 characters") String feedback
) {}
