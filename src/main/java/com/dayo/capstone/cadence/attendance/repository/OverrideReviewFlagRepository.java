package com.dayo.capstone.cadence.attendance.repository;

import com.dayo.capstone.cadence.attendance.enums.OverrideFlagRoute;
import com.dayo.capstone.cadence.attendance.model.OverrideReviewFlag;
import com.dayo.capstone.cadence.common.enums.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OverrideReviewFlagRepository extends JpaRepository<OverrideReviewFlag, Long> {

    // At most one flag per facilitator per institution per window.
    @Query("SELECT COUNT(f) > 0 FROM OverrideReviewFlag f WHERE f.institution.id = :institutionId "
            + "AND f.facilitator.id = :facilitatorId AND f.createdAt >= :since")
    boolean existsSince(@Param("institutionId") Long institutionId, @Param("facilitatorId") Long facilitatorId,
                        @Param("since") LocalDateTime since);

    @Query("SELECT f FROM OverrideReviewFlag f JOIN FETCH f.facilitator WHERE f.institution.id = :institutionId "
            + "ORDER BY f.createdAt DESC")
    List<OverrideReviewFlag> findInInstitution(@Param("institutionId") Long institutionId);

    @Query("SELECT f FROM OverrideReviewFlag f JOIN FETCH f.facilitator WHERE f.publicId = :publicId "
            + "AND f.institution.id = :institutionId")
    Optional<OverrideReviewFlag> findInInstitution(@Param("publicId") UUID publicId,
                                                   @Param("institutionId") Long institutionId);

    @Query("SELECT f FROM OverrideReviewFlag f JOIN FETCH f.facilitator JOIN FETCH f.institution "
            + "WHERE f.routedTo = :route ORDER BY f.createdAt DESC")
    List<OverrideReviewFlag> findRoutedTo(@Param("route") OverrideFlagRoute route);

    @Query("SELECT f FROM OverrideReviewFlag f JOIN FETCH f.facilitator JOIN FETCH f.institution "
            + "WHERE f.publicId = :publicId AND f.routedTo = :route")
    Optional<OverrideReviewFlag> findRoutedTo(@Param("publicId") UUID publicId, @Param("route") OverrideFlagRoute route);

    // Holders of {@code permission} here: an active grant of an active role,
    // institution-wide (no cohort) or scoped to one of these cohorts.
    @Query("SELECT DISTINCT a.user.id FROM UserAdminRoleAssignment a JOIN a.adminRole r JOIN r.permissions p "
            + "LEFT JOIN a.cohort c WHERE a.isActive = true AND r.isActive = true AND r.institution.id = :institutionId "
            + "AND p = :permission AND (c IS NULL OR c.id IN :cohortIds)")
    List<Long> findPermissionHolders(@Param("institutionId") Long institutionId,
                                     @Param("permission") Permission permission,
                                     @Param("cohortIds") Collection<Long> cohortIds);
}
