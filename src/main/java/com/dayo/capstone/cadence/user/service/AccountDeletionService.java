package com.dayo.capstone.cadence.user.service;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.common.service.FileStorageService;
import com.dayo.capstone.cadence.institution.service.MembershipService;
import com.dayo.capstone.cadence.notification.repository.NotificationRepository;
import com.dayo.capstone.cadence.notification.repository.PushSubscriptionRepository;
import com.dayo.capstone.cadence.security.repository.EmailVerificationTokenRepository;
import com.dayo.capstone.cadence.security.repository.PasswordResetTokenRepository;
import com.dayo.capstone.cadence.security.repository.PhoneVerificationTokenRepository;
import com.dayo.capstone.cadence.security.repository.RefreshTokenRepository;
import com.dayo.capstone.cadence.security.repository.WebAuthnCredentialRepository;
import com.dayo.capstone.cadence.security.service.SessionTokenService;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Deleting your own account (PRD Section 9). Needs the password again, and is
 * refused while you're the only SUPER_ADMIN of any institution.
 *
 * Anonymises rather than hard-deletes: name, email, phone, student id, profile
 * image and password are removed, and so are push subscriptions, signed-in
 * devices (refresh tokens, after every session is signed out), biometric
 * credentials, pending reset, verification and phone codes, and the person's
 * own notifications. Attendance, submissions, enrolments, memberships,
 * messages and audit rows stay, attached to the anonymised account ("Deleted
 * User"), so cohort statistics and the audit trail survive. The deletion is
 * audited with no personal data.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountDeletionService {

    private final UserRepository userRepository;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;
    private final FileStorageService fileStorageService;
    private final SessionTokenService sessionTokenService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final WebAuthnCredentialRepository webAuthnCredentialRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final EmailVerificationTokenRepository emailVerificationTokenRepository;
    private final PhoneVerificationTokenRepository phoneVerificationTokenRepository;
    private final NotificationRepository notificationRepository;
    private final AuditLogService auditLogService;

    @Transactional
    public void deleteOwnAccount(UUID userPublicId, String password, String rawAccessToken) {
        User user = userRepository.findByPublicId(userPublicId)
                .filter(u -> !u.isDeleted())
                .orElseThrow(() -> new IllegalArgumentException("This account has already been deleted"));
        if (password == null || user.getPasswordHash() == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new IllegalArgumentException("That password isn't right");
        }
        if (membershipService.isSoleOwnerSomewhere(user)) {
            throw new IllegalArgumentException("You're the only super admin of an institution. "
                    + "Make someone else a super admin there before deleting your account.");
        }
        String role = user.isPlatformAdmin() ? "[PLATFORM_ADMIN]" : user.getRoles().toString();

        // Every session ends now: refresh tokens revoked, this access token blocked.
        sessionTokenService.signOutEverywhere(user, rawAccessToken);
        refreshTokenRepository.deleteByUser(user);
        pushSubscriptionRepository.deleteByUser(user);
        webAuthnCredentialRepository.deleteByUser(user);
        passwordResetTokenRepository.deleteByUser(user);
        emailVerificationTokenRepository.deleteByUser(user);
        phoneVerificationTokenRepository.deleteByUser(user);
        notificationRepository.deleteByRecipient(user);

        String image = user.getProfileImageUrl();
        user.setFirstName("Deleted");
        user.setLastName("User");
        user.setMiddleName(null);
        user.setEmail("deleted-" + user.getId() + "@anonymized.local");
        user.setPhoneNumber(null);
        user.setPhoneVerified(false);
        user.setInstitutionStudentId(null);
        user.setProfileImageUrl(null);
        user.setWebAuthnCapable(false);
        user.setPasswordHash(null);
        user.setDeleted(true);
        userRepository.save(user);
        if (image != null) {
            try {
                fileStorageService.delete(image);
            } catch (Exception e) {
                log.warn("Profile image not removed from storage: userPublicId={}", userPublicId);
            }
        }

        auditLogService.log(userPublicId, role, AuditAction.DELETE, "User", userPublicId);
        log.info("Account deleted and anonymised: userPublicId={}", userPublicId);
    }
}
