package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.common.exception.ConflictException;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.consent.dto.ConsentStatusResponse;
import com.dayo.capstone.cadence.security.service.SessionTokenService;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Giving and withdrawing consent (PRD Section 9).
 *
 * Consent belongs to the person, not to an institution: one state across
 * every institution they're in. Giving or withdrawing twice (double-click,
 * two tabs, two devices) changes nothing the second time and records one
 * audit row. Audit rows carry the consent type and version only.
 *
 * Withdrawing GENERAL consent signs the user out on every device. They can
 * still sign in, but only to give consent again or delete the account.
 * Withdrawing GPS consent records the choice and changes nothing else.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsentService {

    private final UserRepository userRepository;
    private final ConsentPolicy policy;
    private final AuditLogService auditLogService;
    private final SessionTokenService sessionTokenService;

    public String currentVersion() {
        return policy.currentVersion();
    }

    /**
     * Checks a version a sign-up form sent. Null is accepted for forms that
     * don't send one; any other value must be the current version, so a page
     * left open across a notice change can't record agreement to old text.
     */
    public void requireCurrentIfGiven(String shownVersion) {
        if (shownVersion != null && !shownVersion.trim().equals(policy.currentVersion())) {
            throw new ConflictException("The privacy notice has changed since this page was opened. "
                    + "Reload the page and review it before continuing.");
        }
    }

    /** Consent given while creating an account (sign-up, institution sign-up, invite acceptance). */
    public void recordAtAccountCreation(User saved) {
        policy.recordGeneral(saved, LocalDateTime.now());
        userRepository.save(saved);
        audit(saved, AuditAction.CONSENT_GIVEN, ConsentType.GENERAL, policy.currentVersion());
    }

    @Transactional(readOnly = true)
    public ConsentStatusResponse status(UUID userPublicId) {
        User user = userRepository.findByPublicId(userPublicId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userPublicId));
        return toStatus(user);
    }

    @Transactional
    public ConsentStatusResponse give(UUID userPublicId, ConsentType type, String shownVersion) {
        if (shownVersion == null) {
            throw new IllegalArgumentException("Consent version is required");
        }
        requireCurrentIfGiven(shownVersion);
        User user = locked(userPublicId);
        LocalDateTime now = LocalDateTime.now();
        String version = policy.currentVersion();

        if (type == ConsentType.GENERAL) {
            if (!policy.consentRequired(user)) {
                return toStatus(user); // already given at this version
            }
            policy.recordGeneral(user, now);
        } else {
            if (policy.consentRequired(user)) {
                throw new ConflictException("Agree to the privacy notice first.");
            }
            if (user.isGpsConsentGiven() && version.equals(user.getGpsConsentVersion())) {
                return toStatus(user);
            }
            user.setGpsConsentGiven(true);
            user.setGpsConsentVersion(version);
            user.setGpsConsentTimestamp(now);
        }
        audit(user, AuditAction.CONSENT_GIVEN, type, version);
        log.info("Consent given: userPublicId={}, type={}, version={}", user.getPublicId(), type, version);
        return toStatus(user);
    }

    /**
     * @param rawAccessToken the token of the request withdrawing, so this
     *                       device is signed out at once (GENERAL only)
     */
    @Transactional
    public ConsentStatusResponse withdraw(UUID userPublicId, ConsentType type, String rawAccessToken) {
        User user = locked(userPublicId);
        LocalDateTime now = LocalDateTime.now();

        if (type == ConsentType.GPS) {
            if (user.isGpsConsentGiven()) {
                withdrawGps(user, now);
            }
            return toStatus(user);
        }

        if (user.isConsentGiven()) {
            String version = user.getConsentVersion();
            user.setConsentGiven(false);
            user.setConsentWithdrawnAt(now);
            // Purpose-specific consent can't outlive consent to the notice itself.
            if (user.isGpsConsentGiven()) {
                withdrawGps(user, now);
            }
            audit(user, AuditAction.CONSENT_WITHDRAWN, ConsentType.GENERAL, version);
            log.info("Consent withdrawn: userPublicId={}, type=GENERAL", user.getPublicId());
        }
        // Every device is signed out, also on a repeat (a second tab still holds a session).
        sessionTokenService.signOutEverywhere(user, rawAccessToken);
        return toStatus(user);
    }

    private void withdrawGps(User user, LocalDateTime now) {
        String version = user.getGpsConsentVersion();
        user.setGpsConsentGiven(false);
        user.setGpsConsentTimestamp(now);
        audit(user, AuditAction.CONSENT_WITHDRAWN, ConsentType.GPS, version);
        log.info("Consent withdrawn: userPublicId={}, type=GPS", user.getPublicId());
    }

    private User locked(UUID userPublicId) {
        return userRepository.findForUpdateByPublicId(userPublicId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userPublicId));
    }

    private void audit(User user, AuditAction action, ConsentType type, String version) {
        String detail = "{\"type\":\"" + type.name() + "\",\"version\":" + (version == null ? "null" : "\"" + jsonSafe(version) + "\"") + "}";
        auditLogService.log(user.getPublicId(), "USER", action, "User", user.getPublicId(), null, detail);
    }

    private static String jsonSafe(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private ConsentStatusResponse toStatus(User u) {
        return new ConsentStatusResponse(policy.currentVersion(), policy.consentRequired(u),
                u.isConsentGiven(), u.getConsentVersion(), u.getConsentTimestamp(), u.getConsentWithdrawnAt(),
                u.isGpsConsentGiven(), u.getGpsConsentVersion(), u.getGpsConsentTimestamp());
    }
}
