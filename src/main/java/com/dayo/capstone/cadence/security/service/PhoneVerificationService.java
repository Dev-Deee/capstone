package com.dayo.capstone.cadence.security.service;

import com.dayo.capstone.cadence.common.exception.ConflictException;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.common.exception.TooManyRequestsException;
import com.dayo.capstone.cadence.security.model.PhoneVerificationToken;
import com.dayo.capstone.cadence.security.repository.PhoneVerificationTokenRepository;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Phone number verification by a 6-digit code sent as a text.
 *
 * Off unless PHONE_VERIFICATION_ENABLED=true: no SMS provider is chosen yet, and
 * nothing in Cadence requires a verified number, so nobody is ever blocked on a
 * code that can't arrive. In the prod profile, switching it on while
 * SMS_PROVIDER=log fails startup.
 *
 * Codes are stored hashed and tied to the number they were sent to. Each expires
 * (10 min), allows a few wrong guesses (5), and can't be re-sent within the
 * cooldown (60 s). Sends are capped per number and per IP over 24 hours.
 * A code is never logged.
 */
@Slf4j
@Service
public class PhoneVerificationService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final PhoneVerificationTokenRepository tokens;
    private final UserRepository users;
    private final SmsService smsService;
    private final JwtService jwtService;
    private final TransactionTemplate transactions;
    private final Environment environment;
    private final PersonalDataHasher hasher;

    private final boolean enabled;
    private final Duration codeTtl;
    private final int maxAttempts;
    private final Duration resendCooldown;
    private final int dailyCapPerNumber;
    private final int dailyCapPerIp;

    public PhoneVerificationService(PhoneVerificationTokenRepository tokens, UserRepository users,
                                    SmsService smsService, JwtService jwtService,
                                    TransactionTemplate transactions, Environment environment,
                                    PersonalDataHasher hasher,
                                    @Value("${app.phone-verification.enabled:false}") boolean enabled,
                                    @Value("${app.phone-verification.code-ttl:PT10M}") Duration codeTtl,
                                    @Value("${app.phone-verification.max-attempts:5}") int maxAttempts,
                                    @Value("${app.phone-verification.resend-cooldown:PT60S}") Duration resendCooldown,
                                    @Value("${app.phone-verification.daily-cap-per-number:5}") int dailyCapPerNumber,
                                    @Value("${app.phone-verification.daily-cap-per-ip:20}") int dailyCapPerIp) {
        this.tokens = tokens;
        this.users = users;
        this.smsService = smsService;
        this.jwtService = jwtService;
        this.transactions = transactions;
        this.environment = environment;
        this.hasher = hasher;
        this.enabled = enabled;
        this.codeTtl = codeTtl;
        this.maxAttempts = maxAttempts;
        this.resendCooldown = resendCooldown;
        this.dailyCapPerNumber = dailyCapPerNumber;
        this.dailyCapPerIp = dailyCapPerIp;
    }

    @PostConstruct
    void checkConfiguration() {
        if (enabled && !smsService.canDeliver()) {
            if (environment.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("PHONE_VERIFICATION_ENABLED=true but SMS_PROVIDER=log sends nothing: "
                        + "set a real SMS_PROVIDER or turn phone verification off");
            }
            log.warn("Phone verification is on but SMS_PROVIDER=log: codes are not sent anywhere");
        }
        log.info("Phone verification: {}", enabled ? "on" : "off");
    }

    /** Whether the Verify button should be shown at all. */
    public boolean isEnabled() {
        return enabled;
    }

    @Transactional
    public void send(UUID userPublicId, String ipAddress) {
        requireEnabled();
        User user = activeUser(userPublicId);
        String phone = user.getPhoneNumber();
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("No phone number on file for this account");
        }
        if (user.isPhoneVerified()) {
            throw new ConflictException("This phone number is already verified");
        }

        LocalDateTime now = LocalDateTime.now();
        tokens.findFirstByUserAndSendFailedFalseOrderByCreatedAtDesc(user)
                .filter(last -> last.getCreatedAt().isAfter(now.minus(resendCooldown)))
                .ifPresent(last -> {
                    long wait = Math.max(1, Duration.between(now, last.getCreatedAt().plus(resendCooldown)).toSeconds());
                    throw new TooManyRequestsException("Please wait " + wait + " seconds before asking for another code.");
                });
        String phoneHash = hash(phone.trim());
        String ipHash = hash(ipAddress == null ? "" : ipAddress);
        LocalDateTime dayAgo = now.minusHours(24);
        if (tokens.countByPhoneHashAndSendFailedFalseAndCreatedAtAfter(phoneHash, dayAgo) >= dailyCapPerNumber
                || tokens.countByIpHashAndSendFailedFalseAndCreatedAtAfter(ipHash, dayAgo) >= dailyCapPerIp) {
            throw new TooManyRequestsException("Too many codes requested today. Please try again tomorrow.");
        }

        cancelOutstanding(user);
        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        PhoneVerificationToken token = new PhoneVerificationToken();
        token.setUser(user);
        token.setTokenHash(codeHash(user, code));
        token.setPhoneHash(phoneHash);
        token.setIpHash(ipHash);
        token.setExpiresAt(now.plus(codeTtl));
        Long tokenId = tokens.save(token).getId();

        // Send only once the code is committed, so a failure can find and cancel it.
        Runnable sendIt = () -> smsService.sendOtp(phone, code, () -> markSendFailed(tokenId));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendIt.run();
                }
            });
        } else {
            sendIt.run();
        }
        log.info("Phone verification code issued: userPublicId={}", user.getPublicId());
    }

    // A wrong guess must stay counted even though the request fails.
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void verify(UUID userPublicId, String code) {
        requireEnabled();
        User user = activeUser(userPublicId);
        PhoneVerificationToken token = tokens.findActiveForUpdate(user, LocalDateTime.now())
                .orElseThrow(() -> new IllegalArgumentException("That code has expired. Ask for a new one."));

        String phone = user.getPhoneNumber();
        if (phone == null || !MessageDigest.isEqual(bytes(hash(phone.trim())), bytes(token.getPhoneHash()))) {
            // The number changed after the code was sent.
            token.setUsed(true);
            throw new IllegalArgumentException("That code was sent to a different number. Ask for a new one.");
        }
        if (!MessageDigest.isEqual(bytes(codeHash(user, code)), bytes(token.getTokenHash()))) {
            token.setAttempts(token.getAttempts() + 1);
            if (token.getAttempts() >= maxAttempts) {
                token.setUsed(true);
                throw new IllegalArgumentException("Too many wrong codes. Ask for a new one.");
            }
            throw new IllegalArgumentException("That code isn't right. Check it and try again.");
        }

        token.setUsed(true);
        user.setPhoneVerified(true);
        users.save(user);
        log.info("Phone verified: userPublicId={}", user.getPublicId());
    }

    /** Called when a user's number changes: codes sent to the old number stop working. */
    @Transactional
    public void cancelOutstanding(User user) {
        tokens.findByUserAndUsedFalse(user).forEach(t -> t.setUsed(true));
    }

    private void markSendFailed(Long tokenId) {
        transactions.executeWithoutResult(status -> tokens.findById(tokenId).ifPresent(t -> {
            t.setSendFailed(true);
            t.setUsed(true);
        }));
        log.warn("Phone verification code cancelled: the text could not be sent");
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new ConflictException("Phone verification isn't available yet.");
        }
    }

    private User activeUser(UUID publicId) {
        return users.findByPublicId(publicId)
                .filter(u -> !u.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + publicId));
    }

    private String codeHash(User user, String code) {
        return jwtService.hashToken(user.getPublicId() + ":" + code);
    }

    // Phone numbers and IPs: keyed, so they can't be recovered by trying every number.
    private String hash(String value) {
        return hasher.hash(value);
    }

    private static byte[] bytes(String s) {
        return s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
    }
}
