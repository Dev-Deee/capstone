package com.dayo.capstone.cadence.admin.repository;

import com.dayo.capstone.cadence.common.enums.Permission;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.dayo.capstone.cadence.admin.model.UserAdminRoleAssignment;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserAdminRoleAssignmentRepository extends JpaRepository<UserAdminRoleAssignment, Long> {
    List<UserAdminRoleAssignment> findByUserAndIsActiveTrue(User user);

    // Who holds {@code permission} for any of these cohorts here: an active grant
    // of an active role, institution-wide (no cohort) or scoped to one of them.
    // A grant scoped to another cohort is left out.
    @Query("SELECT DISTINCT a.user.id FROM UserAdminRoleAssignment a JOIN a.adminRole r JOIN r.permissions p "
            + "LEFT JOIN a.cohort c WHERE a.isActive = true AND r.isActive = true AND r.institution.id = :institutionId "
            + "AND p = :permission AND (c IS NULL OR c.id IN :cohortIds)")
    List<Long> findHoldersForCohorts(@Param("institutionId") Long institutionId,
                                     @Param("permission") Permission permission,
                                     @Param("cohortIds") java.util.Collection<Long> cohortIds);
}