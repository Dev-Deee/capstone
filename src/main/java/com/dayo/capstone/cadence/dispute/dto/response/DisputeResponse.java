package com.dayo.capstone.cadence.dispute.dto.response;

import lombok.Builder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A dispute as one viewer may see it. adminNote, passedToAdminAt and
 * passedByName are null for anyone who isn't an admin with MANAGE_DISPUTES
 * for the cohort or the super admin (always null for the student).
 * canUphold and canDecline say what this viewer may do now.
 *
 * itemLabel: "Mathematics" (class), "Daily check-in" or the assignment title.
 * currentValue: the record as it stands ("ABSENT" when there is no record),
 * or the grade in words. gradingType and maxMarks: grade disputes only, so a
 * reviewer can enter the corrected grade.
 */
@Builder
public record DisputeResponse(
        UUID publicId,
        String kind,
        String status,
        String outcome,
        UUID studentPublicId,
        String studentName,
        UUID cohortPublicId,
        String cohortName,
        UUID subjectPublicId,
        String subjectName,
        UUID itemPublicId,
        String itemLabel,
        LocalDate itemDate,
        String currentValue,
        String gradingType,
        Integer maxMarks,
        String requestedStatus,
        String reason,
        String resolutionNote,
        String resolvedByName,
        LocalDateTime createdAt,
        LocalDateTime reviewStartedAt,
        LocalDateTime resolvedAt,
        LocalDateTime withdrawnAt,
        LocalDateTime passedToAdminAt,
        String passedByName,
        String adminNote,
        boolean canUphold,
        boolean canDecline,
        boolean canPass
) {}
