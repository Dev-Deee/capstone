package com.dayo.capstone.cadence.security.model;

import com.dayo.capstone.cadence.common.BaseEntity;
import com.dayo.capstone.cadence.user.model.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Same shape as EmailVerificationToken. tokenHash stores SHA-256 of
 * (userPublicId + ":" + code) so that two users who happen to receive
 * the same 6-digit code never produce the same stored hash, keeping the
 * unique constraint safe.
 */
@Entity
@Table(name = "phone_verification_token")
@Getter
@Setter
@NoArgsConstructor
public class PhoneVerificationToken extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    private boolean used = false;

    // Wrong codes entered against this token; it is cancelled at the limit.
    @Column(name = "attempts", nullable = false)
    private int attempts = 0;

    // HMAC-SHA256 (PersonalDataHasher) of the number the code was sent to (no plain number stored here):
    // a code only verifies that number, and daily caps count per number.
    @Column(name = "phone_hash")
    private String phoneHash;

    // HMAC-SHA256 (PersonalDataHasher) of the requesting IP address, for the per-IP daily cap.
    @Column(name = "ip_hash")
    private String ipHash;

    // Every send attempt failed: never usable, and not counted against limits.
    @Column(name = "send_failed", nullable = false)
    private boolean sendFailed = false;

    public boolean isValid() {
        return !used && !sendFailed && expiresAt.isAfter(LocalDateTime.now());
    }
}
