package com.dayo.capstone.cadence.attendance.service;

import com.dayo.capstone.cadence.admin.model.UserAdminRoleAssignment;
import com.dayo.capstone.cadence.admin.service.AdminPermissionService;
import com.dayo.capstone.cadence.attendance.dto.response.AtRiskFlagResponse;
import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagStatus;
import com.dayo.capstone.cadence.attendance.model.AttendanceFlag;
import com.dayo.capstone.cadence.attendance.repository.AttendanceFlagRepository;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.cohort.model.FacilitatorCohort;
import com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * PRD Section 13.3: who sees and acts on at-risk attendance flags.
 *  - SUPER_ADMIN: every flag in the institution.
 *  - ADMIN holding VIEW_AT_RISK_FLAGS: institution-wide grant, every flag; a
 *    cohort-scoped grant, the flags in those cohorts (subject and cohort-wide).
 *  - FACILITATOR: subject flags for the subjects they teach in that cohort,
 *    never cohort-wide ones.
 * Students and anyone else see nothing; a hidden flag is a 404, like a
 * missing one. Status changes are audited with the statuses only, never the
 * note.
 */
@Service
@RequiredArgsConstructor
public class AtRiskFlagService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AttendanceFlagRepository flagRepository;
    private final FacilitatorCohortRepository facilitatorCohortRepository;
    private final AdminPermissionService adminPermissionService;
    private final AuditLogService auditLogService;

    /** What one viewer may see, worked out once per request. */
    private record Scope(boolean all, Set<Long> cohorts, Set<String> teaching) {
        boolean sees(AttendanceFlag f) {
            if (all || cohorts.contains(f.getCohort().getId())) return true;
            return f.getSubject() != null && teaching.contains(f.getCohort().getId() + ":" + f.getSubject().getId());
        }
    }

    private Scope scopeOf(User viewer, Long institutionId) {
        boolean all = viewer.hasRole(Role.SUPER_ADMIN);
        Set<Long> cohorts = new HashSet<>();
        if (!all && viewer.hasRole(Role.ADMIN)) {
            for (UserAdminRoleAssignment g : adminPermissionService.activeGrantsInCurrentInstitution(viewer)) {
                if (!g.getAdminRole().getPermissions().contains(Permission.VIEW_AT_RISK_FLAGS)) continue;
                if (g.getCohort() == null) all = true;
                else cohorts.add(g.getCohort().getId());
            }
        }
        Set<String> teaching = new HashSet<>();
        if (!all && viewer.hasRole(Role.FACILITATOR)) {
            for (FacilitatorCohort fc : facilitatorCohortRepository.findByFacilitatorAndIsActiveTrue(viewer)) {
                if (!fc.getCohort().getInstitution().getId().equals(institutionId)) continue;
                teaching.add(fc.getCohort().getId() + ":" + fc.getSubject().getId());
            }
        }
        return new Scope(all, cohorts, teaching);
    }

    @Transactional(readOnly = true)
    public List<AtRiskFlagResponse> list(User viewer, Long institutionId, UUID cohortPublicId, UUID subjectPublicId,
                                         AtRiskFlagStatus status) {
        Scope scope = scopeOf(viewer, institutionId);
        return flagRepository.findInInstitution(institutionId).stream()
                .filter(scope::sees)
                .filter(f -> cohortPublicId == null || f.getCohort().getPublicId().equals(cohortPublicId))
                .filter(f -> subjectPublicId == null
                        || (f.getSubject() != null && f.getSubject().getPublicId().equals(subjectPublicId)))
                .filter(f -> status == null || f.getStatus() == status)
                .map(AtRiskFlagService::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public AtRiskFlagResponse get(User viewer, Long institutionId, UUID flagPublicId) {
        return toResponse(visible(viewer, institutionId, flagPublicId));
    }

    @Transactional
    public AtRiskFlagResponse acknowledge(User viewer, Long institutionId, UUID flagPublicId) {
        AttendanceFlag flag = visible(viewer, institutionId, flagPublicId);
        transition(flag, AtRiskFlagStatus.ACKNOWLEDGED, null, viewer);
        return toResponse(flag);
    }

    @Transactional
    public AtRiskFlagResponse resolve(User viewer, Long institutionId, UUID flagPublicId, String note) {
        AttendanceFlag flag = visible(viewer, institutionId, flagPublicId);
        transition(flag, AtRiskFlagStatus.RESOLVED, note, viewer);
        return toResponse(flag);
    }

    private AttendanceFlag visible(User viewer, Long institutionId, UUID flagPublicId) {
        AttendanceFlag flag = flagRepository.findInInstitution(flagPublicId, institutionId)
                .orElseThrow(() -> new ResourceNotFoundException("At-risk flag not found: " + flagPublicId));
        if (!scopeOf(viewer, institutionId).sees(flag)) {
            throw new ResourceNotFoundException("At-risk flag not found: " + flagPublicId);
        }
        return flag;
    }

    // OPEN → ACKNOWLEDGED → RESOLVED; OPEN may resolve directly.
    private void transition(AttendanceFlag flag, AtRiskFlagStatus to, String note, User actor) {
        AtRiskFlagStatus from = flag.getStatus();
        boolean allowed = switch (to) {
            case ACKNOWLEDGED -> from == AtRiskFlagStatus.OPEN;
            case RESOLVED -> from != AtRiskFlagStatus.RESOLVED;
            case OPEN -> false;
        };
        if (!allowed) throw new IllegalArgumentException("This flag is already " + from.name().toLowerCase());
        flag.setStatus(to);
        if (to == AtRiskFlagStatus.ACKNOWLEDGED) flag.setAcknowledgedAt(LocalDateTime.now());
        if (to == AtRiskFlagStatus.RESOLVED) {
            flag.setResolvedAt(LocalDateTime.now());
            if (note != null && !note.isBlank()) flag.setNote(note.trim());
        }
        flagRepository.save(flag);
        auditLogService.log(actor.getPublicId(), actor.getRoles().toString(), AuditAction.UPDATE, "AttendanceFlag",
                flag.getPublicId(), "{\"status\":\"" + from + "\"}", "{\"status\":\"" + to + "\"}");
    }

    static AtRiskFlagResponse toResponse(AttendanceFlag f) {
        return AtRiskFlagResponse.builder()
                .publicId(f.getPublicId())
                .studentPublicId(f.getStudent().getPublicId())
                .studentName(f.getStudent().getFullName())
                .cohortPublicId(f.getCohort().getPublicId())
                .cohortName(f.getCohort().getName())
                .subjectPublicId(f.getSubject() == null ? null : f.getSubject().getPublicId())
                .subjectName(f.getSubject() == null ? null : f.getSubject().getName())
                .flagType(f.getFlagType().name())
                .summary(summary(f))
                .metrics(f.getTriggerMetrics())
                .status(f.getStatus().name())
                .stillPresent(f.isStillPresent())
                .detectedAt(f.getDetectedAt())
                .lastCheckedAt(f.getLastCheckedAt())
                .acknowledgedAt(f.getAcknowledgedAt())
                .resolvedAt(f.getResolvedAt())
                .note(f.getNote())
                .build();
    }

    // The figures in plain words, e.g. "Attended 2 of 7 sessions in the last 4 weeks (29%)".
    static String summary(AttendanceFlag f) {
        JsonNode m;
        try {
            m = JSON.readTree(f.getTriggerMetrics());
        } catch (Exception e) {
            return "";
        }
        int window = m.path("windowDays").asInt(0);
        String over = window % 7 == 0 && window > 0 ? "the last " + (window / 7) + " weeks" : "the last " + window + " days";
        return switch (f.getFlagType()) {
            case LOW_ATTENDANCE -> "Attended " + m.path("attended").asInt() + " of " + m.path("eligible").asInt()
                    + " sessions in " + over + " (" + m.path("ratePercent").asInt() + "%)";
            case CONSECUTIVE_ABSENCES -> "Missed the last " + m.path("missedInARow").asInt() + " sessions in a row";
            case SEVERAL_SUBJECTS -> "Attendance patterns in " + m.path("flaggedSubjects").asInt() + " of "
                    + m.path("subjectsWithSessions").asInt() + " subjects";
            case LOW_DAILY_CHECK_IN -> "Checked in on " + m.path("checkedIn").asInt() + " of " + m.path("days").asInt()
                    + " days in " + over + " (" + m.path("ratePercent").asInt() + "%)";
        };
    }
}
