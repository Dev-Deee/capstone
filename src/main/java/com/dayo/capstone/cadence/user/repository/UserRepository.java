package com.dayo.capstone.cadence.user.repository;

import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByPublicId(UUID publicId);

    // Serialises consent changes for one user: a double-click or two tabs give one result and one audit row.
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.publicId = :publicId")
    Optional<User> findForUpdateByPublicId(@org.springframework.data.repository.query.Param("publicId") UUID publicId);
    Optional<User> findByEmail(String email);
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findByPhoneNumber(String phoneNumber);
    boolean existsByEmail(String email);
    boolean existsByPhoneNumber(String phoneNumber);

    long countByIsDeletedFalse();

    // Platform admins (User.isPlatformAdmin), the last routing tier for review flags.
    @org.springframework.data.jpa.repository.Query("SELECT u.id FROM User u WHERE u.isPlatformAdmin = true AND u.isDeleted = false ORDER BY u.id")
    java.util.List<Long> findPlatformAdminIds();

    // Of these users, those who withdrew consent and haven't given it again (User.isConsentWithdrawn).
    @org.springframework.data.jpa.repository.Query("SELECT u.id FROM User u WHERE u.id IN :ids "
            + "AND u.consentWithdrawnAt IS NOT NULL AND u.consentGiven = false")
    java.util.List<Long> findConsentWithdrawnIds(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);
}
