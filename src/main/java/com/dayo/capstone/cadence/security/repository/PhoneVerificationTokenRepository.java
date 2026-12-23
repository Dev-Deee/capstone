package com.dayo.capstone.cadence.security.repository;

import com.dayo.capstone.cadence.security.model.PhoneVerificationToken;
import com.dayo.capstone.cadence.user.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PhoneVerificationTokenRepository extends JpaRepository<PhoneVerificationToken, Long> {

    List<PhoneVerificationToken> findByUser(User user);

    List<PhoneVerificationToken> findByUserAndUsedFalse(User user);

    // The code being verified, locked so two parallel attempts can't both count or both succeed.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PhoneVerificationToken t where t.user = :user and t.used = false and t.sendFailed = false "
            + "and t.expiresAt > :now order by t.createdAt desc limit 1")
    Optional<PhoneVerificationToken> findActiveForUpdate(@Param("user") User user, @Param("now") LocalDateTime now);

    Optional<PhoneVerificationToken> findFirstByUserAndSendFailedFalseOrderByCreatedAtDesc(User user);

    long countByPhoneHashAndSendFailedFalseAndCreatedAtAfter(String phoneHash, LocalDateTime since);

    long countByIpHashAndSendFailedFalseAndCreatedAtAfter(String ipHash, LocalDateTime since);

    @org.springframework.data.jpa.repository.Modifying
    void deleteByUser(User user);
}
