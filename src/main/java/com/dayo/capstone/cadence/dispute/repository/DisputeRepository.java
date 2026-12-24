package com.dayo.capstone.cadence.dispute.repository;

import com.dayo.capstone.cadence.dispute.enums.DisputeStatus;
import com.dayo.capstone.cadence.dispute.model.Dispute;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DisputeRepository extends JpaRepository<Dispute, Long> {

    boolean existsByItemKeyAndStatusIn(String itemKey, Collection<DisputeStatus> statuses);

    @Query("SELECT d FROM Dispute d JOIN FETCH d.student JOIN FETCH d.cohort LEFT JOIN FETCH d.subject "
            + "WHERE d.institution.id = :institutionId ORDER BY d.createdAt DESC, d.id DESC")
    List<Dispute> findInInstitution(@Param("institutionId") Long institutionId);

    @Query("SELECT d FROM Dispute d JOIN FETCH d.student JOIN FETCH d.cohort LEFT JOIN FETCH d.subject "
            + "WHERE d.publicId = :publicId AND d.institution.id = :institutionId")
    Optional<Dispute> findInInstitution(@Param("publicId") UUID publicId, @Param("institutionId") Long institutionId);

    @Query("SELECT d FROM Dispute d JOIN FETCH d.cohort LEFT JOIN FETCH d.subject "
            + "WHERE d.student.id = :studentId AND d.institution.id = :institutionId ORDER BY d.createdAt DESC, d.id DESC")
    List<Dispute> findMine(@Param("studentId") Long studentId, @Param("institutionId") Long institutionId);

    // For the GPS purge, when it's built (PRD 18.2): a class record with an
    // unresolved dispute must keep its location data.
    @Query("SELECT COUNT(d) > 0 FROM Dispute d WHERE d.session.id = :sessionId AND d.student.id = :studentId "
            + "AND d.status IN (com.dayo.capstone.cadence.dispute.enums.DisputeStatus.OPEN, "
            + "com.dayo.capstone.cadence.dispute.enums.DisputeStatus.IN_REVIEW)")
    boolean hasUnresolvedForClass(@Param("sessionId") Long sessionId, @Param("studentId") Long studentId);

    // The same for a daily check-in. Location (latitude, longitude) is stored on
    // ResumptionAttendanceRecord, so this is the one the GPS purge needs most.
    @Query("SELECT COUNT(d) > 0 FROM Dispute d WHERE d.resumptionSession.id = :resumptionSessionId AND d.student.id = :studentId "
            + "AND d.status IN (com.dayo.capstone.cadence.dispute.enums.DisputeStatus.OPEN, "
            + "com.dayo.capstone.cadence.dispute.enums.DisputeStatus.IN_REVIEW)")
    boolean hasUnresolvedForDailyCheckIn(@Param("resumptionSessionId") Long resumptionSessionId, @Param("studentId") Long studentId);
}
