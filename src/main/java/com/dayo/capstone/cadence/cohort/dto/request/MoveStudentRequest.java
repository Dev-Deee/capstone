package com.dayo.capstone.cadence.cohort.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Move a student from the cohort in the path to this one. */
public record MoveStudentRequest(
        @NotNull UUID toCohortPublicId
) {}
