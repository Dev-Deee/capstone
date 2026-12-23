package com.dayo.capstone.cadence.attendance.dto.request;

import jakarta.validation.constraints.Size;

/** Optional note on how a review flag was resolved. */
public record ResolveOverrideFlagRequest(
        @Size(max = 2000) String note
) {}
