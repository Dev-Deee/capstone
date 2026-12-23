package com.dayo.capstone.cadence.analytics.controller;

import org.springframework.web.bind.annotation.RequestParam;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.admin.service.AdminPermissionService;
import com.dayo.capstone.cadence.analytics.dto.InstitutionAnalyticsResponse;
import com.dayo.capstone.cadence.analytics.dto.StudentAttendanceDetail;
import com.dayo.capstone.cadence.attendance.service.AttendanceRecordService;
import com.dayo.capstone.cadence.attendance.service.ResumptionAttendanceRecordService;
import com.dayo.capstone.cadence.analytics.service.InstitutionAnalyticsService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.service.InstitutionService;
import com.dayo.capstone.cadence.security.CadencePrincipal;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.service.UserService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

// The analytics dashboard. Same rule as the admin attendance reports:
// VIEW_INSTITUTION_ANALYTICS (super admins exempt); a cohort-scoped grant
// only ever counts its own cohorts.
@RestController
@RequestMapping("/api/admin/analytics")
@RequiredArgsConstructor
@Tag(name = "Institution Analytics", description = "Attendance analytics across the caller's visible cohorts")
public class InstitutionAnalyticsController {

    private final InstitutionAnalyticsService analyticsService;
    private final InstitutionService institutionService;
    private final UserService userService;
    private final AdminPermissionService adminPermissionService;
    private final ResumptionAttendanceRecordService resumptionAttendanceRecordService;
    private final AttendanceRecordService attendanceRecordService;

    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN')")
    @GetMapping
    public ResponseEntity<InstitutionAnalyticsResponse> get(
            @AuthenticationPrincipal CadencePrincipal principal,
            @RequestParam(defaultValue = "30") int days
    ) {
        if (days < 7 || days > 90) {
            throw new IllegalArgumentException("days must be between 7 and 90");
        }
        User caller = userService.findEntityByPublicId(principal.userPublicId());
        Institution institution = institutionService.findEntityByUserPublicId(principal.userPublicId());
        Predicate<Cohort> visible = cohort -> true;
        if (!caller.hasRole(Role.SUPER_ADMIN)) {
            adminPermissionService.requirePermission(caller, Permission.VIEW_INSTITUTION_ANALYTICS);
            visible = cohort -> adminPermissionService.hasPermissionForCohort(
                    caller, Permission.VIEW_INSTITUTION_ANALYTICS, cohort);
        }
        return ResponseEntity.ok(analyticsService.compute(institution, visible, days));
    }

    // One student's campus and class attendance, for the admin's person page.
    // Same permission, applied to the student's cohort.
    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN')")
    @GetMapping("/students/{publicId}")
    public ResponseEntity<StudentAttendanceDetail> student(
            @AuthenticationPrincipal CadencePrincipal principal,
            @PathVariable UUID publicId,
            @RequestParam(required = false) UUID cohortPublicId
    ) {
        User caller = userService.findEntityByPublicId(principal.userPublicId());
        Institution institution = institutionService.findEntityByUserPublicId(principal.userPublicId());
        User student = userService.findInCallerInstitution(publicId, caller); // 404 outside the institution
        // A student may be in several cohorts here: show the ones this caller may
        // view (a cohort-scoped grant sees its cohort only), or the one asked for.
        List<CohortEnrollment> all = analyticsService.activeEnrollmentsIn(student, institution);
        List<CohortEnrollment> visible = all.stream()
                .filter(e -> cohortPublicId == null || e.getCohort().getPublicId().equals(cohortPublicId))
                .filter(e -> caller.hasRole(Role.SUPER_ADMIN) || adminPermissionService.hasPermissionForCohort(
                        caller, Permission.VIEW_INSTITUTION_ANALYTICS, e.getCohort()))
                .toList();
        if (!caller.hasRole(Role.SUPER_ADMIN)) {
            if (all.isEmpty()) {
                adminPermissionService.requirePermission(caller, Permission.VIEW_INSTITUTION_ANALYTICS);
            } else if (visible.isEmpty()) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Missing required permission: " + Permission.VIEW_INSTITUTION_ANALYTICS + " for this cohort");
            }
        }
        if (visible.isEmpty()) {
            return ResponseEntity.ok(StudentAttendanceDetail.builder()
                    .cohorts(List.of()).resumption(List.of()).classes(List.of()).build());
        }
        return ResponseEntity.ok(StudentAttendanceDetail.builder()
                .cohortPublicId(visible.get(0).getCohort().getPublicId())
                .cohortName(visible.get(0).getCohort().getName())
                .cohorts(visible.stream().map(e -> new StudentAttendanceDetail.CohortRef(
                        e.getCohort().getPublicId(), e.getCohort().getName())).toList())
                .resumption(resumptionAttendanceRecordService.historyFor(student, visible))
                .classes(attendanceRecordService.historyFor(student, visible))
                .build());
    }
}
