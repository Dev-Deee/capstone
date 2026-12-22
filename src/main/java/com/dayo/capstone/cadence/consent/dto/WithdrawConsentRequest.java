package com.dayo.capstone.cadence.consent.dto;

import com.dayo.capstone.cadence.consent.ConsentType;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class WithdrawConsentRequest {
    @NotNull(message = "Consent type is required")
    private ConsentType type;
}
