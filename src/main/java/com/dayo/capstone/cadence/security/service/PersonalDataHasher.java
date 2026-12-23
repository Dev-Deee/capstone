package com.dayo.capstone.cadence.security.service;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Keyed hashes (HMAC-SHA256) of personal data that is stored only to be
 * compared or counted, never read back: phone numbers and IP addresses on
 * phone verification codes. A plain hash of a phone number can be reversed by
 * trying every number; with a server secret it can't, without the secret.
 *
 * The secret comes from PII_HASH_SECRET. The prod profile refuses to start
 * without one (at least 32 characters). Elsewhere a fixed development key is
 * used, with a warning. Changing the secret makes earlier hashes unmatchable:
 * the per-number and per-IP daily caps start again, and codes issued before the
 * change can't be confirmed (they expire within minutes anyway).
 */
@Slf4j
@Component
public class PersonalDataHasher {

    static final int MIN_SECRET_LENGTH = 32;
    private static final String DEV_KEY = "cadence-development-only-hash-key-not-secret";

    private final Environment environment;
    private final String configured;
    private SecretKeySpec key;

    public PersonalDataHasher(Environment environment, @Value("${app.pii-hash.secret:}") String secret) {
        this.environment = environment;
        this.configured = secret == null ? "" : secret.trim();
    }

    @PostConstruct
    void init() {
        String secret = configured;
        if (secret.length() < MIN_SECRET_LENGTH) {
            if (environment.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("PII_HASH_SECRET must be set (at least " + MIN_SECRET_LENGTH
                        + " characters) in the prod profile");
            }
            if (!secret.isEmpty()) log.warn("PII_HASH_SECRET is shorter than {} characters", MIN_SECRET_LENGTH);
            else log.warn("PII_HASH_SECRET is not set: using the development key (never use this in production)");
            if (secret.isEmpty()) secret = DEV_KEY;
        }
        key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String hash(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return Base64.getEncoder().encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Unable to hash", e);
        }
    }
}
