package com.dayo.capstone.cadence.attendance.dto.request;

import jakarta.validation.constraints.Size;

/** Optional note on how an at-risk flag was resolved. Never copied into the audit log. */
public record ResolveAtRiskFlagRequest(
        @Size(max = 1000) String note
) {}
