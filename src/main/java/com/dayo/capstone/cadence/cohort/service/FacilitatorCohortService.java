package com.dayo.capstone.cadence.cohort.service;

import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Membership;
import com.dayo.capstone.cadence.common.tenant.TenantContext;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.admin.service.AdminPermissionService;
import com.dayo.capstone.cadence.cohort.dto.request.AssignFacilitatorRequest;
import com.dayo.capstone.cadence.cohort.dto.response.FacilitatorCohortResponse;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.FacilitatorCohort;
import com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.institution.service.SubjectService;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class FacilitatorCohortService {

    private final FacilitatorCohortRepository facilitatorCohortRepository;
    private final CohortService cohortService;
    private final SubjectService subjectService;
    private final UserService userService;
    private final AdminPermissionService adminPermissionService;
    private final AuditLogService auditLogService;

    @Transactional
    public FacilitatorCohortResponse assign(AssignFacilitatorRequest request, Institution callerInstitution) {
        // Every lookup scoped to the caller's own institution — a
        // Management user at Institution A cannot assign a facilitator
        // to a Cohort or Subject belonging to Institution B (Section 18.1).
        Cohort cohort = cohortService.findEntityByPublicIdScopedToInstitution(
                UUID.fromString(request.getCohortPublicId()), callerInstitution);
        Subject subject = subjectService.findEntityByPublicIdScopedToInstitution(
                UUID.fromString(request.getSubjectPublicId()), callerInstitution);
        User facilitator = userService.findEntityByPublicId(UUID.fromString(request.getFacilitatorPublicId()));

        if (!facilitator.hasRole(Role.FACILITATOR)) {
            throw new IllegalArgumentException("Target user does not hold the FACILITATOR role");
        }

        // (facilitator, cohort, subject) is unique, and removal only deactivates,
        // so assigning again after a removal reactivates the same row.
        FacilitatorCohort assignment = facilitatorCohortRepository
                .findByFacilitatorAndCohortAndSubject(facilitator, cohort, subject)
                .map(existing -> {
                    if (existing.isActive()) {
                        throw new IllegalArgumentException(
                                "This facilitator is already assigned to this subject in this cohort");
                    }
                    return existing;
                })
                .orElseGet(FacilitatorCohort::new);
        assignment.setFacilitator(facilitator);
        assignment.setCohort(cohort);
        assignment.setSubject(subject);
        assignment.setAssignedAt(LocalDateTime.now());
        assignment.setActive(true);

        FacilitatorCohort saved = facilitatorCohortRepository.save(assignment);
        log.info("Facilitator assigned: facilitatorPublicId={}, cohortPublicId={}, subjectPublicId={}",
                facilitator.getPublicId(), cohort.getPublicId(), subject.getPublicId());

        return toResponse(saved);
    }

    // The caller's own assignments in the institution this request acts in.
    @Transactional(readOnly = true)
    public List<FacilitatorCohortResponse> getForFacilitator(UUID facilitatorPublicId) {
        User facilitator = userService.findEntityByPublicId(facilitatorPublicId);
        Long here = TenantContext.institutionId();
        return facilitatorCohortRepository.findByFacilitatorAndIsActiveTrue(facilitator).stream()
                .filter(fc -> here != null && fc.getCohort().getInstitution().getId().equals(here))
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    private FacilitatorCohortResponse toResponse(FacilitatorCohort fc) {
        return FacilitatorCohortResponse.builder()
                .publicId(fc.getPublicId())
                .facilitatorPublicId(fc.getFacilitator().getPublicId())
                .cohortPublicId(fc.getCohort().getPublicId())
                .subjectPublicId(fc.getSubject().getPublicId())
                .assignedAt(fc.getAssignedAt())
                .isActive(fc.isActive())
                .facilitatorName(fc.getFacilitator().getFullName())
                .cohortName(fc.getCohort().getName())
                .subjectName(fc.getSubject().getName())
                .facilitatorActive(fc.getFacilitator().isActive() && !fc.getFacilitator().isDeleted()
                        && fc.getFacilitator().membershipIn(fc.getCohort().getInstitution().getId())
                                .map(Membership::isActive).orElse(false))
                .build();
    }

    /**
     * Active assignments in this institution that the caller may manage: all of
     * them for a SUPER_ADMIN or an institution-wide MANAGE_FACILITATOR_ASSIGNMENTS
     * grant, only the granted cohorts' for cohort-scoped grants. Optionally one cohort.
     */
    @Transactional(readOnly = true)
    public List<FacilitatorCohortResponse> listForAdmin(User caller, Institution institution, UUID cohortPublicId) {
        List<FacilitatorCohort> all = facilitatorCohortRepository.findActiveInInstitution(institution.getId());
        if (cohortPublicId != null) {
            Cohort cohort = cohortService.findEntityByPublicIdScopedToInstitution(cohortPublicId, institution);
            all = all.stream().filter(fc -> fc.getCohort().getId().equals(cohort.getId())).toList();
        }
        if (!caller.hasRole(Role.SUPER_ADMIN)) {
            adminPermissionService.requirePermission(caller, Permission.MANAGE_FACILITATOR_ASSIGNMENTS);
            all = all.stream()
                    .filter(fc -> adminPermissionService.hasPermissionForCohort(
                            caller, Permission.MANAGE_FACILITATOR_ASSIGNMENTS, fc.getCohort()))
                    .toList();
        }
        return all.stream().map(this::toResponse).toList();
    }

    /**
     * Ends an assignment. The row is kept (inactive) so sessions, assignments and
     * history that name it stay intact; assigning again reactivates it.
     */
    @Transactional
    public void remove(UUID assignmentPublicId, User caller, Institution institution) {
        FacilitatorCohort fc = facilitatorCohortRepository.findByPublicId(assignmentPublicId)
                .filter(a -> a.getCohort().getInstitution().getId().equals(institution.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Facilitator assignment not found: " + assignmentPublicId));
        if (!caller.hasRole(Role.SUPER_ADMIN)) {
            adminPermissionService.requirePermissionForCohort(caller, Permission.MANAGE_FACILITATOR_ASSIGNMENTS, fc.getCohort());
        }
        if (!fc.isActive()) {
            return; // already removed (double-click, two tabs)
        }
        fc.setActive(false);
        facilitatorCohortRepository.save(fc);
        auditLogService.log(caller.getPublicId(), caller.getRoles().toString(), AuditAction.DELETE,
                "FacilitatorCohort", fc.getPublicId(), "{\"isActive\":true}", "{\"isActive\":false}");
        log.info("Facilitator assignment removed: assignmentPublicId={}, by={}", fc.getPublicId(), caller.getPublicId());
    }
}
