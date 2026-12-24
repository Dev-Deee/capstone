package com.dayo.capstone.cadence.dispute.dto.request;

import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.dispute.enums.DisputeKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * A student asking about one item (B2). Give the id that matches the kind:
 * sessionPublicId for CLASS_ATTENDANCE, resumptionSessionPublicId for
 * DAILY_CHECK_IN, submissionPublicId for GRADE. requestedStatus (PRESENT or
 * LATE) is required for attendance and not allowed for a grade.
 */
public record RaiseDisputeRequest(
        @NotNull(message = "Say what this is about") DisputeKind kind,
        UUID sessionPublicId,
        UUID resumptionSessionPublicId,
        UUID submissionPublicId,
        AttendanceStatus requestedStatus,
        @NotBlank(message = "Say what's wrong")
        @Size(max = 1000, message = "Keep it to 1,000 characters") String reason
) {}
