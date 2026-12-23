package com.dayo.capstone.cadence.institution.controller;

import com.dayo.capstone.cadence.audit.service.PlatformAccessAuditService;
import com.dayo.capstone.cadence.institution.dto.request.ChangeInstitutionStatusRequest;
import com.dayo.capstone.cadence.institution.dto.response.PlatformInstitutionRow;
import com.dayo.capstone.cadence.institution.dto.response.PlatformOverview;
import com.dayo.capstone.cadence.institution.service.PlatformService;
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

// Platform admins only: the cross-institution console.
@RestController
@RequestMapping("/api/platform")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@Tag(name = "Platform", description = "Platform admin console — every institution, and their status")
public class PlatformController {

    private final PlatformService platformService;
    private final UserService userService;
    private final PlatformAccessAuditService platformAccessAudit;

    @GetMapping("/overview")
    public ResponseEntity<PlatformOverview> overview() {
        return ResponseEntity.ok(platformService.overview());
    }

    // Shows each institution's owner name and email: recorded as PLATFORM_ACCESS
    // on every institution listed. The overview above is counts only.
    @GetMapping("/institutions")
    public ResponseEntity<List<PlatformInstitutionRow>> institutions(@AuthenticationPrincipal CadencePrincipal principal) {
        List<PlatformInstitutionRow> rows = platformService.institutions();
        platformAccessAudit.record(userService.findEntityByPublicId(principal.userPublicId()),
                rows.stream().map(PlatformInstitutionRow::publicId).toList(), "institutions");
        return ResponseEntity.ok(rows);
    }

    @PatchMapping("/institutions/{publicId}/status")
    public ResponseEntity<PlatformInstitutionRow> changeStatus(
            @AuthenticationPrincipal CadencePrincipal principal,
            @PathVariable UUID publicId,
            @Valid @RequestBody ChangeInstitutionStatusRequest request
    ) {
        return ResponseEntity.ok(platformService.changeStatus(
                publicId, request, userService.findEntityByPublicId(principal.userPublicId())));
    }
}
