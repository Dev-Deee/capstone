package com.dayo.capstone.cadence.attendance.repository;

import com.dayo.capstone.cadence.attendance.model.AttendanceFlag;
import com.dayo.capstone.cadence.common.enums.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendanceFlagRepository extends JpaRepository<AttendanceFlag, Long> {

    // A student's open or acknowledged flags in one cohort (at most one per subject and type).
    @Query("SELECT f FROM AttendanceFlag f LEFT JOIN FETCH f.subject WHERE f.student.id = :studentId "
            + "AND f.cohort.id = :cohortId AND f.status <> com.dayo.capstone.cadence.attendance.enums.AtRiskFlagStatus.RESOLVED")
    List<AttendanceFlag> findUnresolved(@Param("studentId") Long studentId, @Param("cohortId") Long cohortId);

    @Query("SELECT f FROM AttendanceFlag f JOIN FETCH f.student JOIN FETCH f.cohort LEFT JOIN FETCH f.subject "
            + "WHERE f.institution.id = :institutionId ORDER BY f.detectedAt DESC, f.id DESC")
    List<AttendanceFlag> findInInstitution(@Param("institutionId") Long institutionId);

    @Query("SELECT f FROM AttendanceFlag f JOIN FETCH f.student JOIN FETCH f.cohort LEFT JOIN FETCH f.subject "
            + "WHERE f.publicId = :publicId AND f.institution.id = :institutionId")
    Optional<AttendanceFlag> findInInstitution(@Param("publicId") UUID publicId, @Param("institutionId") Long institutionId);

    // Holders of {@code permission} here: an active grant of an active role,
    // institution-wide (no cohort) or scoped to one of these cohorts.
    @Query("SELECT DISTINCT a.user.id FROM UserAdminRoleAssignment a JOIN a.adminRole r JOIN r.permissions p "
            + "LEFT JOIN a.cohort c WHERE a.isActive = true AND r.isActive = true AND r.institution.id = :institutionId "
            + "AND p = :permission AND (c IS NULL OR c.id IN :cohortIds)")
    List<Long> findPermissionHolders(@Param("institutionId") Long institutionId,
                                     @Param("permission") Permission permission,
                                     @Param("cohortIds") Collection<Long> cohortIds);
}
