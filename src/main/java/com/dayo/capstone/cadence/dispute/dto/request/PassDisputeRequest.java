package com.dayo.capstone.cadence.dispute.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** "Pass to an admin": a note for admins only, never shown to the student. */
public record PassDisputeRequest(
        @NotBlank(message = "Say why you're passing it on")
        @Size(max = 1000, message = "Keep the note to 1,000 characters") String note
) {}
