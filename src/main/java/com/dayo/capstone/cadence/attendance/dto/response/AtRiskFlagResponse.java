package com.dayo.capstone.cadence.attendance.dto.response;

import lombok.Builder;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An at-risk attendance flag (PRD 13.3, 14). subject fields are null for a
 * cohort-wide pattern. summary states the figures in plain words; metrics is
 * the same snapshot as JSON. stillPresent is false when the latest nightly run
 * no longer found the pattern ("Pattern no longer present").
 */
@Builder
public record AtRiskFlagResponse(
        UUID publicId,
        UUID studentPublicId,
        String studentName,
        UUID cohortPublicId,
        String cohortName,
        UUID subjectPublicId,
        String subjectName,
        String flagType,
        String summary,
        String metrics,
        String status,
        boolean stillPresent,
        LocalDateTime detectedAt,
        LocalDateTime lastCheckedAt,
        LocalDateTime acknowledgedAt,
        LocalDateTime resolvedAt,
        String note
) {}
