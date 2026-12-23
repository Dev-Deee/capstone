package com.dayo.capstone.cadence.user.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Deleting your own account needs your password again. */
public record DeleteAccountRequest(
        @NotBlank(message = "Enter your password to delete your account") String password
) {}
