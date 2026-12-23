package com.dayo.capstone.cadence.attendance.controller;

import com.dayo.capstone.cadence.attendance.dto.request.ResolveOverrideFlagRequest;
import com.dayo.capstone.cadence.attendance.dto.response.OverrideReviewFlagResponse;
import com.dayo.capstone.cadence.attendance.service.OverrideMonitoringService;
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

// PRD Section 6.6: override-rate review flags for this institution's reviewers.
// Who sees what is decided in the service (never the facilitator concerned; a
// cohort-scoped reviewer sees only their cohorts' figures).
@RestController
@RequestMapping("/api/attendance/override-flags")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN')")
@Tag(name = "Override review", description = "Facilitator override-rate review flags (PRD 6.6)")
public class OverrideReviewFlagController {

    private final OverrideMonitoringService monitoringService;
    private final UserService userService;

    @GetMapping
    public ResponseEntity<List<OverrideReviewFlagResponse>> list(@AuthenticationPrincipal CadencePrincipal principal) {
        return ResponseEntity.ok(monitoringService.listForReviewer(caller(principal), TenantContext.institutionId()));
    }

    @GetMapping("/{publicId}")
    public ResponseEntity<OverrideReviewFlagResponse> get(@AuthenticationPrincipal CadencePrincipal principal,
                                                          @PathVariable UUID publicId) {
        return ResponseEntity.ok(monitoringService.getForReviewer(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PostMapping("/{publicId}/acknowledge")
    public ResponseEntity<OverrideReviewFlagResponse> acknowledge(@AuthenticationPrincipal CadencePrincipal principal,
                                                                  @PathVariable UUID publicId) {
        return ResponseEntity.ok(monitoringService.acknowledge(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PostMapping("/{publicId}/resolve")
    public ResponseEntity<OverrideReviewFlagResponse> resolve(@AuthenticationPrincipal CadencePrincipal principal,
                                                              @PathVariable UUID publicId,
                                                              @Valid @RequestBody(required = false) ResolveOverrideFlagRequest request) {
        return ResponseEntity.ok(monitoringService.resolve(caller(principal), TenantContext.institutionId(), publicId,
                request == null ? null : request.note()));
    }

    private User caller(CadencePrincipal principal) {
        return userService.findEntityByPublicId(principal.userPublicId());
    }
}
