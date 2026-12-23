package com.dayo.capstone.cadence.security.repository;

import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.security.model.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {
    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    @org.springframework.data.jpa.repository.Modifying
    void deleteByUser(User user);
}
