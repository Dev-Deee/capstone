package com.dayo.capstone.cadence.cohort.repository;

import java.util.UUID;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.FacilitatorCohort;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FacilitatorCohortRepository extends JpaRepository<FacilitatorCohort, Long> {
    List<FacilitatorCohort> findByFacilitatorAndIsActiveTrue(User facilitator);

    Optional<FacilitatorCohort> findByPublicId(UUID publicId);

    // Every active assignment in one institution, for the admin list.
    @Query("SELECT fc FROM FacilitatorCohort fc JOIN FETCH fc.facilitator JOIN FETCH fc.cohort c JOIN FETCH fc.subject s "
            + "WHERE fc.isActive = true AND c.institution.id = :institutionId ORDER BY c.name, s.name")
    List<FacilitatorCohort> findActiveInInstitution(@Param("institutionId") Long institutionId);
    Optional<FacilitatorCohort> findByFacilitatorAndCohortAndSubject(User facilitator, Cohort cohort, Subject subject);

    // Add — checks ANY active assignment to the cohort, regardless of subject
    boolean existsByFacilitatorAndCohortAndIsActiveTrue(User facilitator, Cohort cohort);

    // Facilitators currently teaching this subject in this cohort.
    @Query("SELECT fc.facilitator.id FROM FacilitatorCohort fc WHERE fc.isActive = true "
            + "AND fc.cohort.id = :cohortId AND fc.subject.id = :subjectId")
    List<Long> findActiveFacilitatorIds(@Param("cohortId") Long cohortId, @Param("subjectId") Long subjectId);
}
