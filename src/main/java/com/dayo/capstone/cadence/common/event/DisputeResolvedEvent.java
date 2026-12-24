package com.dayo.capstone.cadence.common.event;

import java.time.LocalDate;
import java.util.UUID;

/**
 * B2: a student's dispute was answered. Deliberately carries no outcome: the
 * notification (and its email, DISPUTE_RESOLVED is an email type) says only
 * that it was answered. The outcome and note are on the student's page.
 */
public class DisputeResolvedEvent extends DomainEvent {
    private final Long studentId;
    private final UUID disputePublicId;
    private final String kind;
    private final String what;
    private final LocalDate date;

    public DisputeResolvedEvent(Long institutionId, Long actorId, Long studentId, UUID disputePublicId,
                                String kind, String what, LocalDate date) {
        super(institutionId, actorId);
        this.studentId = studentId;
        this.disputePublicId = disputePublicId;
        this.kind = kind;
        this.what = what;
        this.date = date;
    }

    public Long studentId() { return studentId; }
    public UUID disputePublicId() { return disputePublicId; }
    public String kind() { return kind; }
    public String what() { return what; }
    public LocalDate date() { return date; }
}
