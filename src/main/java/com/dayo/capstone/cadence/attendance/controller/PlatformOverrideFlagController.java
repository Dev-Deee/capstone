package com.dayo.capstone.cadence.attendance.controller;

import com.dayo.capstone.cadence.audit.service.PlatformAccessAuditService;
import com.dayo.capstone.cadence.attendance.dto.request.ResolveOverrideFlagRequest;
import com.dayo.capstone.cadence.attendance.dto.response.OverrideReviewFlagResponse;
import com.dayo.capstone.cadence.attendance.service.OverrideMonitoringService;
import com.dayo.capstone.cadence.security.CadencePrincipal;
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

// PRD Sections 6.6 / 18.1: flags routed to platform admins because no one at the
// institution could review them (e.g. the only owner is the facilitator).
@RestController
@RequestMapping("/api/platform/override-flags")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@Tag(name = "Platform", description = "Platform admin console — review flags with no reviewer at their institution")
public class PlatformOverrideFlagController {

    private final OverrideMonitoringService monitoringService;
    private final UserService userService;
    private final PlatformAccessAuditService platformAccessAudit;

    // Facilitator names and cohort figures: recorded as PLATFORM_ACCESS on each
    // institution with a flag in the list.
    @GetMapping
    public ResponseEntity<List<OverrideReviewFlagResponse>> list(@AuthenticationPrincipal CadencePrincipal principal) {
        List<OverrideReviewFlagResponse> flags = monitoringService.listForPlatform();
        platformAccessAudit.record(userService.findEntityByPublicId(principal.userPublicId()),
                flags.stream().map(OverrideReviewFlagResponse::institutionPublicId).distinct().toList(), "override-flags");
        return ResponseEntity.ok(flags);
    }

    @PostMapping("/{publicId}/acknowledge")
    public ResponseEntity<OverrideReviewFlagResponse> acknowledge(@AuthenticationPrincipal CadencePrincipal principal,
                                                                  @PathVariable UUID publicId) {
        return ResponseEntity.ok(monitoringService.acknowledgeForPlatform(
                userService.findEntityByPublicId(principal.userPublicId()), publicId));
    }

    @PostMapping("/{publicId}/resolve")
    public ResponseEntity<OverrideReviewFlagResponse> resolve(@AuthenticationPrincipal CadencePrincipal principal,
                                                              @PathVariable UUID publicId,
                                                              @Valid @RequestBody(required = false) ResolveOverrideFlagRequest request) {
        return ResponseEntity.ok(monitoringService.resolveForPlatform(
                userService.findEntityByPublicId(principal.userPublicId()), publicId,
                request == null ? null : request.note()));
    }
}
