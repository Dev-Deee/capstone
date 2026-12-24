package com.dayo.capstone.cadence.attendance.model;

import com.dayo.capstone.cadence.common.BaseEntity;
import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.enums.VerificationMethod;
import com.dayo.capstone.cadence.user.model.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "attendance_record", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"session_id", "student_id"})
})
@Getter
@Setter
@NoArgsConstructor
public class  AttendanceRecord extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private Session session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @Enumerated(EnumType.STRING)
    private AttendanceStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_method")
    private VerificationMethod verificationMethod;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt;

    @Column(name = "override_reason")
    private String overrideReason;

    // PRD Section 6.12: null when biometric confirmation wasn't required
    // (webAuthnCapable = false); false while pending or after a failed or
    // abandoned confirmation; true only after a verified on-device assertion.
    @Column(name = "web_authn_verified")
    private Boolean webAuthnVerified;

    // PRD Section 6.6: who made the manual override (null for a normal check-in,
    // and for older overrides the audit-log backfill couldn't match). Override-rate
    // monitoring counts only a facilitator's own overrides on their own sessions.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "overridden_by")
    private User overriddenBy;

    // B2: set when this override was made by upholding a dispute (the dispute's
    // publicId), cleared by any later ordinary override. Override-rate
    // monitoring (A4) leaves these out: the facilitator corrected a record
    // because the student asked, not on their own initiative.
    @Column(name = "override_dispute_id")
    private java.util.UUID overrideDisputeId;
}