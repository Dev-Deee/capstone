package com.dayo.capstone.cadence.user.repository;

import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByPublicId(UUID publicId);
    Optional<User> findByEmail(String email);
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findByPhoneNumber(String phoneNumber);
    boolean existsByEmail(String email);
    boolean existsByPhoneNumber(String phoneNumber);

    long countByIsDeletedFalse();

    // Platform admins (User.isPlatformAdmin), the last routing tier for review flags.
    @org.springframework.data.jpa.repository.Query("SELECT u.id FROM User u WHERE u.isPlatformAdmin = true AND u.isDeleted = false ORDER BY u.id")
    java.util.List<Long> findPlatformAdminIds();
}
