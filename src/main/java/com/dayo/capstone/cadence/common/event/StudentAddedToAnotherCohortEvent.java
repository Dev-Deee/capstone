package com.dayo.capstone.cadence.common.event;

import java.util.List;
import java.util.UUID;

/**
 * A student gained an active enrollment while already holding another in the
 * same institution: invite-code join or admin add (not a move, not a first
 * enrollment). A staff invite can't raise it: accepting one is refused for
 * someone who is already a member, so they hold no cohort here yet.
 * Informational, for the institution's admins.
 */
public class StudentAddedToAnotherCohortEvent extends DomainEvent {
    private final Long studentId;
    private final UUID studentPublicId;
    private final String studentName;
    private final Long cohortId;
    private final String cohortName;
    private final List<Long> otherCohortIds;
    private final List<String> otherCohortNames;

    public StudentAddedToAnotherCohortEvent(Long institutionId, Long actorId, Long studentId, UUID studentPublicId,
                                            String studentName, Long cohortId, String cohortName,
                                            List<Long> otherCohortIds, List<String> otherCohortNames) {
        super(institutionId, actorId);
        this.studentId = studentId;
        this.studentPublicId = studentPublicId;
        this.studentName = studentName;
        this.cohortId = cohortId;
        this.cohortName = cohortName;
        this.otherCohortIds = List.copyOf(otherCohortIds);
        this.otherCohortNames = List.copyOf(otherCohortNames);
    }

    public Long studentId() { return studentId; }
    public UUID studentPublicId() { return studentPublicId; }
    public String studentName() { return studentName; }
    public Long cohortId() { return cohortId; }
    public String cohortName() { return cohortName; }
    public List<Long> otherCohortIds() { return otherCohortIds; }
    public List<String> otherCohortNames() { return otherCohortNames; }
}
