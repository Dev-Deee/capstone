package com.dayo.capstone.cadence.consent;

public enum ConsentType {
    /** Consent to the privacy notice. Required to use Cadence. */
    GENERAL,
    /** Purpose-specific: location at check-in (PRD 6.5). Optional; recorded only. */
    GPS
}
