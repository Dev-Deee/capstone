package com.dayo.capstone.cadence.cohort.repository;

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
    // One active enrollment per student per institution: a student can be in a
    // cohort at each institution they belong to. Always ask within one institution.
    @Query("SELECT e FROM CohortEnrollment e WHERE e.student = :student AND e.isActive = true "
            + "AND e.cohort.institution.id = :institutionId")
    Optional<CohortEnrollment> findActiveInInstitution(@Param("student") User student,
                                                       @Param("institutionId") Long institutionId);
    long countByCohortAndIsActiveTrue(Cohort cohort);
    List<CohortEnrollment> findByCohortAndIsActiveTrue(Cohort cohort);
}