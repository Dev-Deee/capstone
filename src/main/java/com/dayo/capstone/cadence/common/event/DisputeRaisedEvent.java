package com.dayo.capstone.cadence.common.event;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * B2: a student raised a dispute. Recipients are the reviewers who can act on
 * it (the subject's facilitators for class and grade disputes, MANAGE_DISPUTES
 * holders for the cohort, and the owners), never the student. The reason
 * isn't carried: reviewers read it on the dispute page.
 *
 * what: the subject's name, "the daily check-in", or the assignment title;
 * date is null for a grade.
 */
public class DisputeRaisedEvent extends DomainEvent {
    private final List<Long> recipientIds;
    private final UUID disputePublicId;
    private final String studentName;
    private final String kind;
    private final String what;
    private final LocalDate date;

    public DisputeRaisedEvent(Long institutionId, Long actorId, List<Long> recipientIds, UUID disputePublicId,
                              String studentName, String kind, String what, LocalDate date) {
        super(institutionId, actorId);
        this.recipientIds = List.copyOf(recipientIds);
        this.disputePublicId = disputePublicId;
        this.studentName = studentName;
        this.kind = kind;
        this.what = what;
        this.date = date;
    }

    public List<Long> recipientIds() { return recipientIds; }
    public UUID disputePublicId() { return disputePublicId; }
    public String studentName() { return studentName; }
    public String kind() { return kind; }
    public String what() { return what; }
    public LocalDate date() { return date; }
}
