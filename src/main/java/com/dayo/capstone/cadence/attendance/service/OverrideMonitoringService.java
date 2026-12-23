package com.dayo.capstone.cadence.attendance.service;

import com.dayo.capstone.cadence.admin.model.UserAdminRoleAssignment;
import com.dayo.capstone.cadence.admin.service.AdminPermissionService;
import com.dayo.capstone.cadence.attendance.dto.response.OverrideReviewFlagResponse;
import com.dayo.capstone.cadence.attendance.enums.OverrideFlagRoute;
import com.dayo.capstone.cadence.attendance.enums.OverrideFlagStatus;
import com.dayo.capstone.cadence.attendance.model.OverrideReviewFlag;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.OverrideReviewFlagRepository;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.repository.CohortRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.common.event.DomainEvents;
import com.dayo.capstone.cadence.common.event.OverrideReviewFlaggedEvent;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.repository.InstitutionRepository;
import com.dayo.capstone.cadence.institution.repository.MembershipRepository;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * PRD Sections 6.6 and 18.1: manual-override rate monitoring.
 *
 * Per facilitator per institution: their own manual overrides on their own class
 * sessions, as a share of all attendance records on those sessions, over a
 * rolling window. Resumption overrides are not counted (no owning facilitator),
 * nor are overrides someone else made on their sessions, nor sessions at another
 * institution. Above the alert threshold, with enough records to mean something,
 * one review flag is raised per facilitator per window and routed to a reviewer
 * who is never that facilitator: holders of REVIEW_ATTENDANCE_OVERRIDES for the
 * cohorts concerned; else the institution's SUPER_ADMINs; else platform admins.
 * The routing decision is audited.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OverrideMonitoringService {

    private final OverrideReviewFlagRepository flagRepository;
    private final AttendanceRecordRepository attendanceRecordRepository;
    private final MembershipRepository membershipRepository;
    private final InstitutionRepository institutionRepository;
    private final UserRepository userRepository;
    private final CohortRepository cohortRepository;
    private final AdminPermissionService adminPermissionService;
    private final AuditLogService auditLogService;
    private final DomainEvents domainEvents;

    @Value("${app.override-monitoring.target-percent:10}")
    private int targetPercent;
    @Value("${app.override-monitoring.alert-percent:15}")
    private int alertPercent;
    @Value("${app.override-monitoring.min-sample:20}")
    private int minSample;
    @Value("${app.override-monitoring.window-days:30}")
    private int windowDays;

    /**
     * Re-checks one facilitator at one institution; raises a flag if due.
     * Serialised per (facilitator, institution) on the membership row, so two
     * overrides committing together raise at most one flag.
     */
    @Transactional
    public Optional<OverrideReviewFlag> evaluate(Long institutionId, Long facilitatorId) {
        Institution institution = institutionRepository.findById(institutionId).orElse(null);
        User facilitator = userRepository.findById(facilitatorId).orElse(null);
        if (institution == null || facilitator == null) return Optional.empty();
        if (membershipRepository.lockByUserAndInstitution(facilitator, institution).isEmpty()) return Optional.empty();

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime since = now.minusDays(windowDays);
        if (flagRepository.existsSince(institutionId, facilitatorId, since)) return Optional.empty();

        List<OverrideReviewFlag.CohortFigure> figures = attendanceRecordRepository
                .overrideFiguresByCohort(facilitatorId, institutionId, since).stream()
                .map(row -> new OverrideReviewFlag.CohortFigure((Long) row[0],
                        ((Number) row[2]).intValue(), ((Number) row[1]).intValue()))
                .sorted(Comparator.comparing(OverrideReviewFlag.CohortFigure::getCohortId))
                .toList();
        int records = figures.stream().mapToInt(OverrideReviewFlag.CohortFigure::getRecordCount).sum();
        int overrides = figures.stream().mapToInt(OverrideReviewFlag.CohortFigure::getOverrideCount).sum();
        if (records < minSample) return Optional.empty();
        // Above the alert threshold, not at it (PRD 6.6).
        if ((long) overrides * 100 <= (long) alertPercent * records) return Optional.empty();

        List<Long> cohortIds = figures.stream().map(OverrideReviewFlag.CohortFigure::getCohortId).toList();
        OverrideFlagRoute route;
        List<Long> recipients = reviewersFor(institutionId, cohortIds, facilitatorId);
        if (!recipients.isEmpty()) {
            route = OverrideFlagRoute.REVIEWERS;
        } else {
            recipients = without(membershipRepository.findActiveUserIdsWithRole(institutionId, Role.SUPER_ADMIN), facilitatorId);
            if (!recipients.isEmpty()) {
                route = OverrideFlagRoute.INSTITUTION_OWNERS;
            } else {
                recipients = without(userRepository.findPlatformAdminIds(), facilitatorId);
                route = recipients.isEmpty() ? OverrideFlagRoute.NONE : OverrideFlagRoute.PLATFORM_ADMINS;
            }
        }

        OverrideReviewFlag flag = new OverrideReviewFlag();
        flag.setInstitution(institution);
        flag.setFacilitator(facilitator);
        flag.setWindowStart(since);
        flag.setWindowEnd(now);
        flag.setOverrideCount(overrides);
        flag.setRecordCount(records);
        flag.setAlertPercent(alertPercent);
        flag.setRoutedTo(route);
        flag.setCohorts(new ArrayList<>(figures));
        OverrideReviewFlag saved = flagRepository.save(flag);

        // The routing decision (PRD 6.6): to whom, how many, never the facilitator.
        auditLogService.log(null, "SYSTEM", AuditAction.CREATE, "OverrideReviewFlag", saved.getPublicId(), null,
                "{\"facilitator\":\"" + facilitator.getPublicId() + "\",\"routedTo\":\"" + route
                        + "\",\"reviewers\":" + recipients.size() + ",\"overrides\":" + overrides
                        + ",\"records\":" + records + "}");
        // Platform admins aren't institution members, so they read flags in the
        // platform console rather than getting an in-app notification here.
        if (route == OverrideFlagRoute.REVIEWERS || route == OverrideFlagRoute.INSTITUTION_OWNERS) {
            domainEvents.publish(new OverrideReviewFlaggedEvent(institutionId, recipients, saved.getPublicId(),
                    facilitator.getFullName(), windowDays));
        }
        log.info("Override review flag raised: flagPublicId={}, institutionPublicId={}, facilitatorPublicId={}, routedTo={}",
                saved.getPublicId(), institution.getPublicId(), facilitator.getPublicId(), route);
        return Optional.of(saved);
    }

    // Active ADMIN members here holding REVIEW_ATTENDANCE_OVERRIDES for any of
    // the cohorts (or institution-wide), minus the facilitator.
    private List<Long> reviewersFor(Long institutionId, List<Long> cohortIds, Long facilitatorId) {
        Set<Long> admins = new HashSet<>(membershipRepository.findActiveUserIdsWithRole(institutionId, Role.ADMIN));
        return without(flagRepository.findPermissionHolders(institutionId, Permission.REVIEW_ATTENDANCE_OVERRIDES, cohortIds)
                .stream().filter(admins::contains).sorted().toList(), facilitatorId);
    }

    private static List<Long> without(List<Long> ids, Long excluded) {
        return ids.stream().filter(id -> !id.equals(excluded)).distinct().toList();
    }

    // ── Reviewers in an institution ───────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OverrideReviewFlagResponse> listForReviewer(User viewer, Long institutionId) {
        return flagRepository.findInInstitution(institutionId).stream()
                .map(f -> view(viewer, f))
                .flatMap(Optional::stream)
                .toList();
    }

    @Transactional(readOnly = true)
    public OverrideReviewFlagResponse getForReviewer(User viewer, Long institutionId, UUID flagPublicId) {
        OverrideReviewFlag flag = visibleFlag(viewer, institutionId, flagPublicId);
        return view(viewer, flag).orElseThrow();
    }

    @Transactional
    public OverrideReviewFlagResponse acknowledge(User viewer, Long institutionId, UUID flagPublicId) {
        OverrideReviewFlag flag = visibleFlag(viewer, institutionId, flagPublicId);
        transition(flag, OverrideFlagStatus.ACKNOWLEDGED, null, viewer);
        return view(viewer, flag).orElseThrow();
    }

    @Transactional
    public OverrideReviewFlagResponse resolve(User viewer, Long institutionId, UUID flagPublicId, String note) {
        OverrideReviewFlag flag = visibleFlag(viewer, institutionId, flagPublicId);
        transition(flag, OverrideFlagStatus.RESOLVED, note, viewer);
        return view(viewer, flag).orElseThrow();
    }

    // Hidden flags (including the viewer's own) are a 404, like a missing one.
    private OverrideReviewFlag visibleFlag(User viewer, Long institutionId, UUID flagPublicId) {
        OverrideReviewFlag flag = flagRepository.findInInstitution(flagPublicId, institutionId)
                .orElseThrow(() -> new ResourceNotFoundException("Review flag not found: " + flagPublicId));
        if (view(viewer, flag).isEmpty()) throw new ResourceNotFoundException("Review flag not found: " + flagPublicId);
        return flag;
    }

    // What this viewer may see of the flag, if anything. Never the facilitator
    // concerned (even an owner, or a holder of the permission). SUPER_ADMIN or an
    // institution-wide grant: everything. A cohort-scoped grant: its cohorts'
    // figures only, no totals.
    private Optional<OverrideReviewFlagResponse> view(User viewer, OverrideReviewFlag flag) {
        if (flag.getFacilitator().getId().equals(viewer.getId())) return Optional.empty();
        boolean full = viewer.hasRole(Role.SUPER_ADMIN);
        Set<Long> scoped = new HashSet<>();
        if (!full && viewer.hasRole(Role.ADMIN)) {
            for (UserAdminRoleAssignment g : adminPermissionService.activeGrantsInCurrentInstitution(viewer)) {
                if (!g.getAdminRole().getPermissions().contains(Permission.REVIEW_ATTENDANCE_OVERRIDES)) continue;
                if (g.getCohort() == null) full = true;
                else scoped.add(g.getCohort().getId());
            }
        }
        if (full) return Optional.of(toResponse(flag, flag.getCohorts(), true));
        List<OverrideReviewFlag.CohortFigure> mine = flag.getCohorts().stream()
                .filter(c -> scoped.contains(c.getCohortId())).toList();
        return mine.isEmpty() ? Optional.empty() : Optional.of(toResponse(flag, mine, false));
    }

    // ── Platform admins (flags routed to them) ────────────────────────────────

    @Transactional(readOnly = true)
    public List<OverrideReviewFlagResponse> listForPlatform() {
        return flagRepository.findRoutedTo(OverrideFlagRoute.PLATFORM_ADMINS).stream()
                .map(f -> toResponse(f, f.getCohorts(), true)).toList();
    }

    @Transactional
    public OverrideReviewFlagResponse acknowledgeForPlatform(User platformAdmin, UUID flagPublicId) {
        OverrideReviewFlag flag = platformFlag(flagPublicId);
        transition(flag, OverrideFlagStatus.ACKNOWLEDGED, null, platformAdmin);
        return toResponse(flag, flag.getCohorts(), true);
    }

    @Transactional
    public OverrideReviewFlagResponse resolveForPlatform(User platformAdmin, UUID flagPublicId, String note) {
        OverrideReviewFlag flag = platformFlag(flagPublicId);
        transition(flag, OverrideFlagStatus.RESOLVED, note, platformAdmin);
        return toResponse(flag, flag.getCohorts(), true);
    }

    private OverrideReviewFlag platformFlag(UUID flagPublicId) {
        return flagRepository.findRoutedTo(flagPublicId, OverrideFlagRoute.PLATFORM_ADMINS)
                .orElseThrow(() -> new ResourceNotFoundException("Review flag not found: " + flagPublicId));
    }

    // OPEN → ACKNOWLEDGED → RESOLVED; OPEN may resolve directly. Audited with
    // the statuses only (the note may hold anything a reviewer typed).
    private void transition(OverrideReviewFlag flag, OverrideFlagStatus to, String note, User actor) {
        OverrideFlagStatus from = flag.getStatus();
        boolean allowed = switch (to) {
            case ACKNOWLEDGED -> from == OverrideFlagStatus.OPEN;
            case RESOLVED -> from != OverrideFlagStatus.RESOLVED;
            case OPEN -> false;
        };
        if (!allowed) throw new IllegalArgumentException("This flag is already " + from.name().toLowerCase());
        flag.setStatus(to);
        if (to == OverrideFlagStatus.ACKNOWLEDGED) flag.setAcknowledgedAt(LocalDateTime.now());
        if (to == OverrideFlagStatus.RESOLVED) {
            flag.setResolvedAt(LocalDateTime.now());
            if (note != null && !note.isBlank()) flag.setNote(note.trim());
        }
        flagRepository.save(flag);
        auditLogService.log(actor.getPublicId(), actor.isPlatformAdmin() ? "[PLATFORM_ADMIN]" : actor.getRoles().toString(),
                AuditAction.UPDATE, "OverrideReviewFlag", flag.getPublicId(),
                "{\"status\":\"" + from + "\"}", "{\"status\":\"" + to + "\"}");
    }

    private OverrideReviewFlagResponse toResponse(OverrideReviewFlag f, List<OverrideReviewFlag.CohortFigure> figures,
                                                  boolean totals) {
        Map<Long, Cohort> cohorts = cohortRepository.findAllById(figures.stream()
                        .map(OverrideReviewFlag.CohortFigure::getCohortId).toList()).stream()
                .collect(Collectors.toMap(Cohort::getId, Function.identity()));
        return OverrideReviewFlagResponse.builder()
                .publicId(f.getPublicId())
                .institutionPublicId(f.getInstitution().getPublicId())
                .institutionName(f.getInstitution().getName())
                .facilitatorPublicId(f.getFacilitator().getPublicId())
                .facilitatorName(f.getFacilitator().getFullName())
                .status(f.getStatus().name())
                .routedTo(f.getRoutedTo().name())
                .windowStart(f.getWindowStart())
                .windowEnd(f.getWindowEnd())
                .overrideCount(totals ? f.getOverrideCount() : null)
                .recordCount(totals ? f.getRecordCount() : null)
                .ratePercent(totals && f.getRecordCount() > 0
                        ? (int) Math.round(f.getOverrideCount() * 100.0 / f.getRecordCount()) : null)
                .alertPercent(f.getAlertPercent())
                .targetPercent(targetPercent)
                .cohorts(figures.stream().map(c -> {
                    Cohort cohort = cohorts.get(c.getCohortId());
                    return new OverrideReviewFlagResponse.CohortFigure(
                            cohort == null ? null : cohort.getPublicId(), cohort == null ? null : cohort.getName(),
                            c.getOverrideCount(), c.getRecordCount());
                }).toList())
                .note(f.getNote())
                .createdAt(f.getCreatedAt())
                .acknowledgedAt(f.getAcknowledgedAt())
                .resolvedAt(f.getResolvedAt())
                .build();
    }
}
