package com.dayo.capstone.cadence.attendance.model;

import com.dayo.capstone.cadence.attendance.enums.OverrideFlagRoute;
import com.dayo.capstone.cadence.attendance.enums.OverrideFlagStatus;
import com.dayo.capstone.cadence.common.BaseEntity;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.user.model.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * PRD Section 6.6: a management review flag, raised when a facilitator's own
 * manual overrides on their own class sessions at one institution go above the
 * alert threshold over the rolling window. A prompt for review, not a finding.
 * The figures are a snapshot at detection time, per cohort.
 */
@Entity
@Table(name = "override_review_flag", indexes = {
        @Index(name = "idx_override_flag_inst_fac", columnList = "institution_id, facilitator_id")
})
@Getter
@Setter
@NoArgsConstructor
public class OverrideReviewFlag extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "institution_id", nullable = false)
    private Institution institution;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "facilitator_id", nullable = false)
    private User facilitator;

    @Column(name = "window_start", nullable = false)
    private LocalDateTime windowStart;

    @Column(name = "window_end", nullable = false)
    private LocalDateTime windowEnd;

    @Column(name = "override_count", nullable = false)
    private int overrideCount;

    @Column(name = "record_count", nullable = false)
    private int recordCount;

    @Column(name = "alert_percent", nullable = false)
    private int alertPercent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OverrideFlagStatus status = OverrideFlagStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(name = "routed_to", nullable = false, length = 30)
    private OverrideFlagRoute routedTo;

    @Column(length = 2000)
    private String note;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "override_review_flag_cohort", joinColumns = @JoinColumn(name = "flag_id"))
    private List<CohortFigure> cohorts = new ArrayList<>();

    /** One cohort's share of the figures (the facilitator's sessions in that cohort). */
    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    public static class CohortFigure {
        @Column(name = "cohort_id", nullable = false)
        private Long cohortId;
        @Column(name = "override_count", nullable = false)
        private int overrideCount;
        @Column(name = "record_count", nullable = false)
        private int recordCount;

        public CohortFigure(Long cohortId, int overrideCount, int recordCount) {
            this.cohortId = cohortId;
            this.overrideCount = overrideCount;
            this.recordCount = recordCount;
        }
    }
}
