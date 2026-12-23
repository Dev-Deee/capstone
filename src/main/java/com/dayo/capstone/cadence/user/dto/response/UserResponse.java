package com.dayo.capstone.cadence.user.dto.response;

import java.util.List;
import com.dayo.capstone.cadence.user.enums.Role;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

@Builder
public record UserResponse(
        UUID publicId,
        UUID institutionPublicId,
        String firstName,
        String middleName,
        String lastName,
        String fullName,
        String email,
        String phoneNumber,
        String profileImageUrl,
        boolean phoneVerified,
        // False while phone verification is switched off: hide the Verify button.
        boolean phoneVerificationAvailable,
        Set<Role> roles,
        boolean consentGiven,
        // True when the user must (re)consent before using Cadence: show the consent screen.
        boolean consentRequired,
        boolean gpsConsentGiven,
        boolean webAuthnCapable,
        LocalDateTime createdAt,
        UUID cohortPublicId,
        String cohortName,
        // Every active cohort here, oldest first (a student may hold several).
        List<CohortRef> cohorts,
        String institutionStudentId,
        boolean active,
        boolean accountPending
) {
    public record CohortRef(UUID publicId, String name) {}
}