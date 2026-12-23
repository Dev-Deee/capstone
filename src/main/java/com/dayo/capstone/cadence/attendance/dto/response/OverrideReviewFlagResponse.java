package com.dayo.capstone.cadence.attendance.dto.response;

import lombok.Builder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A review flag as one reviewer may see it. A cohort-scoped reviewer gets only
 * their cohorts' figures, and the totals (overrideCount, recordCount,
 * ratePercent) are null for them.
 */
@Builder
public record OverrideReviewFlagResponse(
        UUID publicId,
        UUID institutionPublicId,
        String institutionName,
        UUID facilitatorPublicId,
        String facilitatorName,
        String status,
        String routedTo,
        LocalDateTime windowStart,
        LocalDateTime windowEnd,
        Integer overrideCount,
        Integer recordCount,
        Integer ratePercent,
        int alertPercent,
        int targetPercent,
        List<CohortFigure> cohorts,
        String note,
        LocalDateTime createdAt,
        LocalDateTime acknowledgedAt,
        LocalDateTime resolvedAt
) {
    public record CohortFigure(UUID cohortPublicId, String cohortName, int overrideCount, int recordCount) {}
}
