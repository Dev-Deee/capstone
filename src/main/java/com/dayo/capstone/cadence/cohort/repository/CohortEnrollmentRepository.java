package com.dayo.capstone.cadence.cohort.repository;

import java.util.UUID;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CohortEnrollmentRepository extends JpaRepository<CohortEnrollment, Long> {
    Optional<CohortEnrollment> findByStudentAndCohort(User student, Cohort cohort);
    // Any enrollment, active or ended: has this student ever been in this cohort here?
    boolean existsByStudentAndCohort_PublicIdAndCohort_Institution_Id(User student, UUID cohortPublicId, Long institutionId);
    // A student's active enrollments in one institution, oldest first. A student
    // may hold several cohorts per institution; (student, cohort) stays unique.
    @Query("SELECT e FROM CohortEnrollment e JOIN FETCH e.cohort c WHERE e.student = :student AND e.isActive = true "
            + "AND c.institution.id = :institutionId ORDER BY e.enrolledAt ASC, e.id ASC")
    List<CohortEnrollment> findActiveInInstitution(@Param("student") User student,
                                                   @Param("institutionId") Long institutionId);
    long countByCohortAndIsActiveTrue(Cohort cohort);
    List<CohortEnrollment> findByCohortAndIsActiveTrue(Cohort cohort);

    // Serialises the at-risk evaluation of one student in one cohort (AtRiskDetectionService).
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM CohortEnrollment e WHERE e.id = :id")
    Optional<CohortEnrollment> lockById(@Param("id") Long id);
}
