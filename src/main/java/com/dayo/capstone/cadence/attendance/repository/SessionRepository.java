package com.dayo.capstone.cadence.attendance.repository;

import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SessionRepository extends JpaRepository<Session, Long> {
    Optional<Session> findByPublicId(UUID publicId);
    Optional<Session> findBySessionCode(String sessionCode);
    Optional<Session> findByQrToken(String qrToken);

    // Returns sessions that are marked open and not yet expired — used by
    // TOTP attendance validation to find candidates for a student's cohort.
    @Query("SELECT s FROM Session s WHERE s.cohort = :cohort AND s.isOpen = true AND s.expiresAt > CURRENT_TIMESTAMP")
    List<Session> findOpenByCohort(@Param("cohort") Cohort cohort);

    // Attendance history — facilitator sees their own, SUPER_ADMIN sees all.
    List<Session> findByFacilitatorAndCohortAndSubjectOrderByCreatedAtDesc(User facilitator, Cohort cohort, Subject subject);
    List<Session> findByCohortAndSubjectOrderByCreatedAtDesc(Cohort cohort, Subject subject);

    // A student's class history in one of their cohorts — every session since they enrolled in it.
    @Query("SELECT s FROM Session s WHERE s.cohort = :cohort AND s.createdAt >= :since ORDER BY s.createdAt DESC")
    List<Session> findByCohortSince(@Param("cohort") Cohort cohort, @Param("since") LocalDateTime since);

    // Class sessions in this cohort started since {@code since} that have ended:
    // closed by someone, or past their expiry.
    @Query("SELECT s FROM Session s JOIN FETCH s.subject WHERE s.cohort.id = :cohortId AND s.createdAt >= :since "
            + "AND (s.closedAt IS NOT NULL OR s.expiresAt < :now) ORDER BY s.createdAt, s.id")
    List<Session> findEndedSince(@Param("cohortId") Long cohortId, @Param("since") java.time.LocalDateTime since,
                                 @Param("now") java.time.LocalDateTime now);
}
