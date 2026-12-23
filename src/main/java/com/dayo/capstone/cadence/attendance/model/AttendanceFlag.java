package com.dayo.capstone.cadence.attendance.model;

import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagStatus;
import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagType;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.common.BaseEntity;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.user.model.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * PRD Sections 13.3 and 14: an attendance pattern worth a look, found by the
 * nightly rule-based job. "A pattern warranting review, not an automatic
 * accusation" (6.6).
 *
 * subject is null for a cohort-wide pattern. A flag stays open until a person
 * resolves it; each nightly run records whether the pattern is still present
 * (stillPresent, lastCheckedAt) and refreshes triggerMetrics. While a flag is
 * open or acknowledged there's no second one for the same student, cohort,
 * subject and type. The note is never copied into the audit log or a
 * notification.
 */
@Entity
@Table(name = "attendance_flag", indexes = {
        @Index(name = "idx_attendance_flag_inst_status", columnList = "institution_id, status"),
        @Index(name = "idx_attendance_flag_key", columnList = "student_id, cohort_id, subject_id, flag_type")
})
@Getter
@Setter
@NoArgsConstructor
public class AttendanceFlag extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "institution_id", nullable = false)
    private Institution institution;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cohort_id", nullable = false)
    private Cohort cohort;

    // Null: a cohort-wide pattern.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subject_id")
    private Subject subject;

    @Enumerated(EnumType.STRING)
    @Column(name = "flag_type", nullable = false, length = 30)
    private AtRiskFlagType flagType;

    // The figures behind the flag, as JSON, refreshed by each nightly run.
    @Column(name = "trigger_metrics", nullable = false, length = 500)
    private String triggerMetrics;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AtRiskFlagStatus status = AtRiskFlagStatus.OPEN;

    @Column(name = "still_present", nullable = false)
    private boolean stillPresent = true;

    @Column(name = "detected_at", nullable = false)
    private LocalDateTime detectedAt;

    @Column(name = "last_checked_at", nullable = false)
    private LocalDateTime lastCheckedAt;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(length = 1000)
    private String note;
}
