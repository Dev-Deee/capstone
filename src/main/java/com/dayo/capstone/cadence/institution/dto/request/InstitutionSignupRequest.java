package com.dayo.capstone.cadence.institution.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import com.dayo.capstone.cadence.common.validation.StrongPassword;
import com.dayo.capstone.cadence.common.validation.ValidPhone;
import com.dayo.capstone.cadence.common.validation.ValidEmail;

// Self-serve sign-up: a brand-new person founds a brand-new institution.
@Getter
@Setter
public class InstitutionSignupRequest {
    @NotBlank(message = "Institution name is required")
    @Size(max = 120)
    private String institutionName;

    @NotBlank(message = "Choose an address for your institution")
    private String handle;

    @NotBlank(message = "First name is required")
    private String firstName;

    @NotBlank(message = "Last name is required")
    private String lastName;

    @NotBlank(message = "Email is required")
    @ValidEmail
    private String email;

    @NotBlank(message = "Phone number is required")
    @ValidPhone
    private String phoneNumber;

    @NotBlank(message = "Password is required")
    @StrongPassword
    private String password;

    @NotNull(message = "Consent must be explicitly given")
    private Boolean consentGiven;

    // Optional: the privacy-notice version shown with the consent box; if sent, it must be current.
    private String consentVersion;
}
