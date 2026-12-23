package com.dayo.capstone.cadence.attendance.controller;

import com.dayo.capstone.cadence.attendance.dto.request.ResolveAtRiskFlagRequest;
import com.dayo.capstone.cadence.attendance.dto.response.AtRiskFlagResponse;
import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagStatus;
import com.dayo.capstone.cadence.attendance.service.AtRiskFlagService;
import com.dayo.capstone.cadence.common.tenant.TenantContext;
import com.dayo.capstone.cadence.security.CadencePrincipal;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.service.UserService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

// PRD Sections 13.3 and 14: at-risk attendance flags for staff. Who sees which
// flags is decided in AtRiskFlagService; students get none in B1.
@RestController
@RequestMapping("/api/attendance/at-risk-flags")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN') or hasRole('FACILITATOR')")
@Tag(name = "At-risk flags", description = "Attendance patterns worth a look (PRD 13.3, 14)")
public class AtRiskFlagController {

    private final AtRiskFlagService flagService;
    private final UserService userService;

    @GetMapping
    public ResponseEntity<List<AtRiskFlagResponse>> list(@AuthenticationPrincipal CadencePrincipal principal,
                                                         @RequestParam(required = false) UUID cohortPublicId,
                                                         @RequestParam(required = false) UUID subjectPublicId,
                                                         @RequestParam(required = false) AtRiskFlagStatus status) {
        return ResponseEntity.ok(flagService.list(caller(principal), TenantContext.institutionId(),
                cohortPublicId, subjectPublicId, status));
    }

    @GetMapping("/{publicId}")
    public ResponseEntity<AtRiskFlagResponse> get(@AuthenticationPrincipal CadencePrincipal principal,
                                                  @PathVariable UUID publicId) {
        return ResponseEntity.ok(flagService.get(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PostMapping("/{publicId}/acknowledge")
    public ResponseEntity<AtRiskFlagResponse> acknowledge(@AuthenticationPrincipal CadencePrincipal principal,
                                                          @PathVariable UUID publicId) {
        return ResponseEntity.ok(flagService.acknowledge(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PostMapping("/{publicId}/resolve")
    public ResponseEntity<AtRiskFlagResponse> resolve(@AuthenticationPrincipal CadencePrincipal principal,
                                                      @PathVariable UUID publicId,
                                                      @Valid @RequestBody(required = false) ResolveAtRiskFlagRequest request) {
        return ResponseEntity.ok(flagService.resolve(caller(principal), TenantContext.institutionId(), publicId,
                request == null ? null : request.note()));
    }

    private User caller(CadencePrincipal principal) {
        return userService.findEntityByPublicId(principal.userPublicId());
    }
}
