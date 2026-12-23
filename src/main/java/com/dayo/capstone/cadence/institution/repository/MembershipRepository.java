package com.dayo.capstone.cadence.institution.repository;

import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Membership;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipRepository extends JpaRepository<Membership, Long> {
    Optional<Membership> findByUserAndInstitution(User user, Institution institution);

    // Serialises enrollment changes for one student in one institution, so two
    // parallel joins can't leave two active enrollments there.
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Membership m WHERE m.user = :user AND m.institution = :institution")
    Optional<Membership> lockByUserAndInstitution(@Param("user") User user, @Param("institution") Institution institution);
    boolean existsByUserAndInstitution(User user, Institution institution);
    List<Membership> findByUserOrderByCreatedAtAsc(User user);
    @Query("SELECT m FROM Membership m JOIN FETCH m.institution WHERE m.user.publicId = :userPublicId AND m.institution.publicId = :institutionPublicId")
    Optional<Membership> findByUserPublicIdAndInstitutionPublicId(
            @Param("userPublicId") UUID userPublicId,
            @Param("institutionPublicId") UUID institutionPublicId);
    @Query("SELECT m FROM Membership m WHERE m.institution = :institution AND m.user.isDeleted = false ORDER BY m.createdAt DESC")
    List<Membership> findMembers(@Param("institution") Institution institution);
    @Query("SELECT COUNT(m) FROM Membership m JOIN m.roles r WHERE m.institution = :institution AND r = :role AND m.isActive = true AND m.user.isDeleted = false")
    long countActiveWithRole(@Param("institution") Institution institution, @Param("role") Role role);
    @Query("SELECT m.user.id FROM Membership m WHERE m.institution.id = :institutionId AND m.user.id IN :userIds AND m.isActive = true AND m.user.isDeleted = false")
    List<Long> findReachableUserIds(@Param("institutionId") Long institutionId, @Param("userIds") java.util.Collection<Long> userIds);
    @Query("SELECT r FROM Membership m JOIN m.roles r WHERE m.user.id = :userId AND m.institution.id = :institutionId")
    List<Role> findReachableRoles(@Param("userId") Long userId, @Param("institutionId") Long institutionId);

    // Every active member holding a role in one institution (e.g. a course for all students).
    @Query("SELECT m.user.id FROM Membership m JOIN m.roles r WHERE m.institution.id = :institutionId AND r = :role AND m.isActive = true AND m.user.isDeleted = false")
    List<Long> findActiveUserIdsWithRole(@Param("institutionId") Long institutionId, @Param("role") Role role);

    // Platform console: active members per institution, as [institutionId, count] rows.
    @Query("SELECT m.institution.id, COUNT(m) FROM Membership m WHERE m.isActive = true AND m.user.isDeleted = false GROUP BY m.institution.id")
    List<Object[]> countActiveMembersByInstitution();

    // Platform console: every institution's active owners, oldest first.
    @Query("SELECT m FROM Membership m JOIN FETCH m.user JOIN m.roles r WHERE r = :role AND m.isActive = true AND m.user.isDeleted = false ORDER BY m.createdAt ASC")
    List<Membership> findActiveWithRole(@Param("role") Role role);
}
