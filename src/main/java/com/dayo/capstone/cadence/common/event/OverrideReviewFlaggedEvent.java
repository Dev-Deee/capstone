package com.dayo.capstone.cadence.common.event;

import java.util.List;
import java.util.UUID;

/**
 * PRD Section 6.6: a facilitator's override rate went above the review level and
 * a flag was routed to these reviewers (never the facilitator). No actor: the
 * system raised it. Figures are left to the flag screen, which applies each
 * reviewer's cohort scope.
 */
public class OverrideReviewFlaggedEvent extends DomainEvent {
    private final List<Long> recipientIds;
    private final UUID flagPublicId;
    private final String facilitatorName;
    private final int windowDays;

    public OverrideReviewFlaggedEvent(Long institutionId, List<Long> recipientIds, UUID flagPublicId,
                                      String facilitatorName, int windowDays) {
        super(institutionId, null);
        this.recipientIds = List.copyOf(recipientIds);
        this.flagPublicId = flagPublicId;
        this.facilitatorName = facilitatorName;
        this.windowDays = windowDays;
    }

    public List<Long> recipientIds() { return recipientIds; }
    public UUID flagPublicId() { return flagPublicId; }
    public String facilitatorName() { return facilitatorName; }
    public int windowDays() { return windowDays; }
}
