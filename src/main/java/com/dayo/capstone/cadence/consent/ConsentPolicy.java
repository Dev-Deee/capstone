package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.user.model.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Which privacy-notice version is current, and whether a user must (re)consent.
 *
 * A user needs to give consent when they never have, when they withdrew it,
 * or when the notice's version has been raised since they did. Until then
 * they can sign in, but only reach their own profile, the consent endpoints,
 * account deletion and sign-out (enforced in JwtAuthFilter).
 *
 * Raise app.consent.current-version (CONSENT_VERSION) together with the text
 * of the privacy notice in the web app; everyone is asked again.
 */
@Component
public class ConsentPolicy {

    private final String currentVersion;

    public ConsentPolicy(@Value("${app.consent.current-version:v1}") String currentVersion) {
        if (currentVersion == null || currentVersion.isBlank()) {
            throw new IllegalStateException("app.consent.current-version must be set");
        }
        this.currentVersion = currentVersion.trim();
    }

    public String currentVersion() {
        return currentVersion;
    }

    public boolean consentRequired(User user) {
        return !user.isConsentGiven() || !currentVersion.equals(user.getConsentVersion());
    }

    /** Sets the general consent fields; the caller audits it where a person gave it. */
    public void recordGeneral(User user, LocalDateTime at) {
        user.setConsentGiven(true);
        user.setConsentTimestamp(at);
        user.setConsentVersion(currentVersion);
        user.setConsentWithdrawnAt(null);
    }
}
