package com.dayo.capstone.cadence.consent.dto;

import com.dayo.capstone.cadence.consent.ConsentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ConsentRequest {
    @NotNull(message = "Consent type is required")
    private ConsentType type;

    // The notice version the person was shown; must still be the current one.
    @NotBlank(message = "Consent version is required")
    private String version;
}
