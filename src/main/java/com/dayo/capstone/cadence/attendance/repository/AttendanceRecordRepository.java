package com.dayo.capstone.cadence.attendance.repository;

import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, Long> {
    Optional<AttendanceRecord> findBySessionAndStudent(Session session, User student);
    List<AttendanceRecord> findBySession(Session session);
    List<AttendanceRecord> findByStudentAndSession_Cohort(User student, Cohort cohort);
    Optional<AttendanceRecord> findByPublicIdAndStudent(UUID publicId, User student);

    // PRD Section 6.6 override rate, per cohort: [cohortId, records, own overrides] for
    // one facilitator's own class sessions at one institution since {@code since}.
    // Only the facilitator's own overrides count; resumption records are a different table.
    // Overrides made by upholding a dispute (B2) still count as records, not as overrides.
    @org.springframework.data.jpa.repository.Query("SELECT s.cohort.id, COUNT(r), "
            + "SUM(CASE WHEN r.verificationMethod = com.dayo.capstone.cadence.attendance.enums.VerificationMethod.MANUAL_OVERRIDE "
            + "AND ob.id = :facilitatorId AND r.overrideDisputeId IS NULL THEN 1 ELSE 0 END) "
            + "FROM AttendanceRecord r JOIN r.session s LEFT JOIN r.overriddenBy ob WHERE s.facilitator.id = :facilitatorId "
            + "AND s.cohort.institution.id = :institutionId AND r.submittedAt >= :since GROUP BY s.cohort.id")
    java.util.List<Object[]> overrideFiguresByCohort(
            @org.springframework.data.repository.query.Param("facilitatorId") Long facilitatorId,
            @org.springframework.data.repository.query.Param("institutionId") Long institutionId,
            @org.springframework.data.repository.query.Param("since") java.time.LocalDateTime since);

    @Query("SELECT r FROM AttendanceRecord r WHERE r.session IN :sessions")
    List<AttendanceRecord> findBySessions(@Param("sessions") java.util.Collection<Session> sessions);
}
