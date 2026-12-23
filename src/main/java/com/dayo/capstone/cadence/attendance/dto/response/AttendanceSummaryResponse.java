package com.dayo.capstone.cadence.attendance.dto.response;

import lombok.Builder;

@Builder
public record AttendanceSummaryResponse(
        int totalDays,
        int daysPresent,
        int daysAbsent,
        int percentPresent,
        // The cohort, or the cohorts' names joined with ", " when the summary covers several.
        String cohortName
) {}
