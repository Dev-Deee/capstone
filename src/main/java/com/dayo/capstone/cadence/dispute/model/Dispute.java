package com.dayo.capstone.cadence.dispute.model;

import com.dayo.capstone.cadence.assignment.model.Submission;
import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.model.ResumptionSession;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.common.BaseEntity;
import com.dayo.capstone.cadence.dispute.enums.DisputeKind;
import com.dayo.capstone.cadence.dispute.enums.DisputeOutcome;
import com.dayo.capstone.cadence.dispute.enums.DisputeStatus;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.user.model.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * B2 (PRD 4.1, 14): a student saying "this record about me is wrong", and a
 * named person answering it. A dispute changes nothing by itself; upholding
 * one goes through the existing override or regrade.
 *
 * Exactly one of session, resumptionSession and submission is set. itemKey
 * names the item ("CLASS_ATTENDANCE:{sessionId}:{studentId}" and so on): at
 * most one unresolved dispute per itemKey, enforced by DisputeService under a
 * lock and by a partial unique index in docker/migrations/2026-12-27_disputes.sql.
 *
 * reason, resolutionNote and adminNote are never copied into the audit log or
 * a notification. adminNote ("Pass to an admin") is shown to admins only.
 * raisedBy is the student in B2; guardians (PRD 18.8) come later.
 */
@Entity
@Table(name = "dispute", indexes = {
        @Index(name = "idx_dispute_inst_status", columnList = "institution_id, status"),
        @Index(name = "idx_dispute_item_key", columnList = "item_key"),
        @Index(name = "idx_dispute_student", columnList = "student_id")
})
@Getter
@Setter
@NoArgsConstructor
public class Dispute extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "institution_id", nullable = false)
    private Institution institution;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cohort_id", nullable = false)
    private Cohort cohort;

    // Null for a daily check-in, which has no subject.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subject_id")
    private Subject subject;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DisputeKind kind;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id")
    private Session session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resumption_session_id")
    private ResumptionSession resumptionSession;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "submission_id")
    private Submission submission;

    @Column(name = "item_key", nullable = false, length = 80)
    private String itemKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "raised_by_id", nullable = false)
    private User raisedBy;

    // Attendance only: what the student says it should be (PRESENT or LATE).
    @Enumerated(EnumType.STRING)
    @Column(name = "requested_status", length = 20)
    private AttendanceStatus requestedStatus;

    @Column(nullable = false, length = 1000)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DisputeStatus status = DisputeStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private DisputeOutcome outcome;

    @Column(name = "resolution_note", length = 1000)
    private String resolutionNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by_id")
    private User resolvedBy;

    @Column(name = "review_started_at")
    private LocalDateTime reviewStartedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "withdrawn_at")
    private LocalDateTime withdrawnAt;

    // "Pass to an admin": a facilitator hands it on with a note only admins see.
    @Column(name = "passed_to_admin_at")
    private LocalDateTime passedToAdminAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "passed_by_id")
    private User passedBy;

    @Column(name = "admin_note", length = 1000)
    private String adminNote;

    public boolean isUnresolved() {
        return status == DisputeStatus.OPEN || status == DisputeStatus.IN_REVIEW;
    }
}
