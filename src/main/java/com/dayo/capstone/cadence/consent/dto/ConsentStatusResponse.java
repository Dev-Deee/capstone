package com.dayo.capstone.cadence.consent.dto;

import java.time.LocalDateTime;

public record ConsentStatusResponse(
        String currentVersion,
        boolean consentRequired,
        boolean consentGiven,
        String consentVersion,
        LocalDateTime consentGivenAt,
        LocalDateTime consentWithdrawnAt,
        boolean gpsConsentGiven,
        String gpsConsentVersion,
        LocalDateTime gpsConsentAt
) {}
