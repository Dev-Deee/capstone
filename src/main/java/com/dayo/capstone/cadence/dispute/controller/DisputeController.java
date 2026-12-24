package com.dayo.capstone.cadence.dispute.controller;

import com.dayo.capstone.cadence.common.tenant.TenantContext;
import com.dayo.capstone.cadence.dispute.dto.request.PassDisputeRequest;
import com.dayo.capstone.cadence.dispute.dto.request.RaiseDisputeRequest;
import com.dayo.capstone.cadence.dispute.dto.request.ResolveDisputeRequest;
import com.dayo.capstone.cadence.dispute.dto.response.DisputeResponse;
import com.dayo.capstone.cadence.dispute.enums.DisputeKind;
import com.dayo.capstone.cadence.dispute.enums.DisputeStatus;
import com.dayo.capstone.cadence.dispute.service.DisputeService;
import com.dayo.capstone.cadence.security.CadencePrincipal;
import com.dayo.capstone.cadence.user.model.User;
import com.dayo.capstone.cadence.user.service.UserService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

// B2: disputes. Students raise and withdraw their own ("Ask about this" in the
// web app); reviewers see the ones they may act on. Who may do what is decided
// in DisputeService.
@RestController
@RequestMapping("/api/disputes")
@RequiredArgsConstructor
@Tag(name = "Disputes", description = "A student asks about an attendance record or a grade (B2)")
public class DisputeController {

    private final DisputeService disputeService;
    private final UserService userService;

    @PreAuthorize("hasRole('STUDENT')")
    @PostMapping
    public ResponseEntity<DisputeResponse> raise(@AuthenticationPrincipal CadencePrincipal principal,
                                                 @Valid @RequestBody RaiseDisputeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(disputeService.raise(caller(principal), TenantContext.institutionId(), request));
    }

    @PreAuthorize("hasRole('STUDENT')")
    @GetMapping("/mine")
    public ResponseEntity<List<DisputeResponse>> mine(@AuthenticationPrincipal CadencePrincipal principal) {
        return ResponseEntity.ok(disputeService.mine(caller(principal), TenantContext.institutionId()));
    }

    @PreAuthorize("hasRole('STUDENT')")
    @PostMapping("/{publicId}/withdraw")
    public ResponseEntity<DisputeResponse> withdraw(@AuthenticationPrincipal CadencePrincipal principal,
                                                    @PathVariable UUID publicId) {
        return ResponseEntity.ok(disputeService.withdraw(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN') or hasRole('FACILITATOR')")
    @GetMapping
    public ResponseEntity<List<DisputeResponse>> list(@AuthenticationPrincipal CadencePrincipal principal,
                                                      @RequestParam(required = false) DisputeStatus status,
                                                      @RequestParam(required = false) UUID cohortPublicId,
                                                      @RequestParam(required = false) DisputeKind kind) {
        return ResponseEntity.ok(disputeService.list(caller(principal), TenantContext.institutionId(), status, cohortPublicId, kind));
    }

    // The student's own, or one the caller may review.
    @GetMapping("/{publicId}")
    public ResponseEntity<DisputeResponse> get(@AuthenticationPrincipal CadencePrincipal principal, @PathVariable UUID publicId) {
        return ResponseEntity.ok(disputeService.get(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN') or hasRole('FACILITATOR')")
    @PostMapping("/{publicId}/start-review")
    public ResponseEntity<DisputeResponse> startReview(@AuthenticationPrincipal CadencePrincipal principal,
                                                       @PathVariable UUID publicId) {
        return ResponseEntity.ok(disputeService.startReview(caller(principal), TenantContext.institutionId(), publicId));
    }

    @PreAuthorize("hasRole('FACILITATOR')")
    @PostMapping("/{publicId}/pass-to-admin")
    public ResponseEntity<DisputeResponse> passToAdmin(@AuthenticationPrincipal CadencePrincipal principal,
                                                       @PathVariable UUID publicId,
                                                       @Valid @RequestBody PassDisputeRequest request) {
        return ResponseEntity.ok(disputeService.passToAdmin(caller(principal), TenantContext.institutionId(), publicId, request.note()));
    }

    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('ADMIN') or hasRole('FACILITATOR')")
    @PostMapping("/{publicId}/resolve")
    public ResponseEntity<DisputeResponse> resolve(@AuthenticationPrincipal CadencePrincipal principal,
                                                   @PathVariable UUID publicId,
                                                   @Valid @RequestBody ResolveDisputeRequest request) {
        return ResponseEntity.ok(disputeService.resolve(caller(principal), TenantContext.institutionId(), publicId, request));
    }

    private User caller(CadencePrincipal principal) {
        return userService.findEntityByPublicId(principal.userPublicId());
    }
}
