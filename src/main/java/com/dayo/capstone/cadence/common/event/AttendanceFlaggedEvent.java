package com.dayo.capstone.cadence.common.event;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * PRD Section 12 ("Attendance flagged"): the nightly at-risk job raised new
 * attendance flags at one institution. Carries, per recipient, only counts and
 * cohort names: no student names, so nothing personal reaches a notification
 * or an email. No actor: the system raised them.
 *
 * The eventId is fixed per institution and night, so each recipient gets at
 * most one at-risk notification per night, even if the job runs again.
 */
public class AttendanceFlaggedEvent extends DomainEvent {

    /** What one recipient may see among tonight's new flags. */
    public record Summary(int students, List<String> cohortNames) {
        public Summary {
            cohortNames = List.copyOf(cohortNames);
        }
    }

    private final Map<Long, Summary> summaries;
    private final LocalDate night;

    public AttendanceFlaggedEvent(Long institutionId, LocalDate night, Map<Long, Summary> summaries) {
        super(institutionId, null, idFor(institutionId, night));
        this.night = night;
        this.summaries = Map.copyOf(summaries);
    }

    static UUID idFor(Long institutionId, LocalDate night) {
        return UUID.nameUUIDFromBytes(("attendance-flagged:" + institutionId + ":" + night).getBytes(StandardCharsets.UTF_8));
    }

    public Map<Long, Summary> summaries() { return summaries; }
    public LocalDate night() { return night; }
}
