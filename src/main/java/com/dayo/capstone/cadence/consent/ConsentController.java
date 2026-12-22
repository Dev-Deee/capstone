package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.consent.dto.ConsentRequest;
import com.dayo.capstone.cadence.consent.dto.ConsentStatusResponse;
import com.dayo.capstone.cadence.consent.dto.WithdrawConsentRequest;
import com.dayo.capstone.cadence.security.CadencePrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Consent to the privacy notice and to purpose-specific processing (PRD 9, 6.5).
 * Reachable while consent is required: it's how a user gives it again.
 */
@RestController
@RequestMapping("/api/consent")
@RequiredArgsConstructor
@Tag(name = "Consent", description = "PRD Section 9 — giving and withdrawing consent")
public class ConsentController {

    private final ConsentService consentService;

    // Public: sign-up and invite pages send this back with the consent box.
    @GetMapping("/version")
    public ResponseEntity<Map<String, String>> currentVersion() {
        return ResponseEntity.ok(Map.of("currentVersion", consentService.currentVersion()));
    }

    @GetMapping
    public ResponseEntity<ConsentStatusResponse> status(@AuthenticationPrincipal CadencePrincipal principal) {
        return ResponseEntity.ok(consentService.status(principal.userPublicId()));
    }

    @PostMapping
    public ResponseEntity<ConsentStatusResponse> give(@AuthenticationPrincipal CadencePrincipal principal,
                                                      @Valid @RequestBody ConsentRequest request) {
        return ResponseEntity.ok(consentService.give(principal.userPublicId(), request.getType(), request.getVersion()));
    }

    // GENERAL signs out every device, this one included: the client should
    // drop its tokens and show the signed-out screen.
    @PostMapping("/withdraw")
    public ResponseEntity<ConsentStatusResponse> withdraw(@AuthenticationPrincipal CadencePrincipal principal,
                                                          @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                                          @Valid @RequestBody WithdrawConsentRequest request) {
        String raw = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : null;
        return ResponseEntity.ok(consentService.withdraw(principal.userPublicId(), request.getType(), raw));
    }
}
