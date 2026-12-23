package com.dayo.capstone.cadence.attendance.service;

import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagType;
import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.model.AttendanceFlag;
import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionAttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionSession;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.repository.AttendanceFlagRepository;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.ResumptionAttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.ResumptionSessionRepository;
import com.dayo.capstone.cadence.attendance.repository.SessionRepository;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.cohort.repository.CohortRepository;
import com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.common.event.AttendanceFlaggedEvent;
import com.dayo.capstone.cadence.common.event.DomainEvents;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.institution.repository.InstitutionRepository;
import com.dayo.capstone.cadence.institution.repository.MembershipRepository;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * PRD Sections 4.1, 13.3, 14 and 18: rule-based, deterministic at-risk
 * attendance detection, run nightly (AtRiskFlagJob).
 *
 * Per student per cohort, over the trailing window:
 *  - per subject first (13.3): eligible sessions are the subject's class
 *    sessions in the cohort that have ended (closed, or past expiry), started
 *    after the student enrolled (18.2). PENDING_BIOMETRIC records are left out
 *    of both counts; no record or ABSENT is a missed session.
 *    LOW_ATTENDANCE: attended under min-rate % with at least min-sessions.
 *    CONSECUTIVE_ABSENCES: the last {@code streak} eligible sessions missed.
 *  - cohort-wide: SEVERAL_SUBJECTS is a roll-up of the subject flags whose
 *    pattern is present (in 2 or more subjects and at least half of the
 *    subjects the student has sessions in), never a blend of raw numbers.
 *    LOW_DAILY_CHECK_IN: daily resumption check-ins under min-rate % with at
 *    least min-daily-days days.
 * Too little data means "not evaluated", never "fine" (18.7): the rule is
 * skipped and an open flag's stillPresent is left as it was.
 *
 * Only active enrolments of students who haven't withdrawn consent are
 * evaluated. A flag stays open until a person resolves it: each run records
 * whether its pattern is still present and refreshes its figures, and while it
 * is open or acknowledged no second flag is raised for the same key. New flags
 * are announced once per recipient per night (AttendanceFlaggedEvent).
 */
@Slf4j
@Service
public class AtRiskDetectionService {

    private final AttendanceFlagRepository flagRepository;
    private final CohortRepository cohortRepository;
    private final CohortEnrollmentRepository enrollmentRepository;
    private final SessionRepository sessionRepository;
    private final AttendanceRecordRepository recordRepository;
    private final ResumptionSessionRepository resumptionSessionRepository;
    private final ResumptionAttendanceRecordRepository resumptionRecordRepository;
    private final FacilitatorCohortRepository facilitatorCohortRepository;
    private final MembershipRepository membershipRepository;
    private final InstitutionRepository institutionRepository;
    private final AuditLogService auditLogService;
    private final DomainEvents domainEvents;
    private final TransactionTemplate tx;

    private final int windowDays;
    private final int minRate;
    private final int minSessions;
    private final int streak;
    private final int minDailyDays;

    public AtRiskDetectionService(AttendanceFlagRepository flagRepository, CohortRepository cohortRepository,
                                  CohortEnrollmentRepository enrollmentRepository, SessionRepository sessionRepository,
                                  AttendanceRecordRepository recordRepository,
                                  ResumptionSessionRepository resumptionSessionRepository,
                                  ResumptionAttendanceRecordRepository resumptionRecordRepository,
                                  FacilitatorCohortRepository facilitatorCohortRepository,
                                  MembershipRepository membershipRepository, InstitutionRepository institutionRepository,
                                  AuditLogService auditLogService, DomainEvents domainEvents,
                                  PlatformTransactionManager transactionManager,
                                  @Value("${app.at-risk.window-days:28}") int windowDays,
                                  @Value("${app.at-risk.min-rate:75}") int minRate,
                                  @Value("${app.at-risk.min-sessions:4}") int minSessions,
                                  @Value("${app.at-risk.streak:3}") int streak,
                                  @Value("${app.at-risk.min-daily-days:5}") int minDailyDays) {
        this.flagRepository = flagRepository;
        this.cohortRepository = cohortRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.sessionRepository = sessionRepository;
        this.recordRepository = recordRepository;
        this.resumptionSessionRepository = resumptionSessionRepository;
        this.resumptionRecordRepository = resumptionRecordRepository;
        this.facilitatorCohortRepository = facilitatorCohortRepository;
        this.membershipRepository = membershipRepository;
        this.institutionRepository = institutionRepository;
        this.auditLogService = auditLogService;
        this.domainEvents = domainEvents;
        this.tx = new TransactionTemplate(transactionManager);
        this.windowDays = windowDays;
        this.minRate = minRate;
        this.minSessions = minSessions;
        this.streak = streak;
        this.minDailyDays = minDailyDays;
    }

    /** What one run did, for logs and tests. */
    public record RunResult(int evaluated, int raised, int notified) {}

    /** One nightly run across every institution that isn't suspended. */
    public RunResult runAll(LocalDateTime now) {
        int evaluated = 0, raised = 0, notified = 0;
        for (Institution institution : institutionRepository.findAll()) {
            if (!institution.isUsable()) continue;
            try {
                RunResult r = runInstitution(institution.getId(), now);
                evaluated += r.evaluated();
                raised += r.raised();
                notified += r.notified();
            } catch (Exception e) {
                log.error("At-risk detection failed: institutionPublicId={}", institution.getPublicId(), e);
            }
        }
        log.info("At-risk detection: evaluated={}, raised={}, recipients={}", evaluated, raised, notified);
        return new RunResult(evaluated, raised, notified);
    }

    /** One institution as of {@code now} (tests pass their own clock). */
    public RunResult runInstitution(Long institutionId, LocalDateTime now) {
        Institution institution = institutionRepository.findById(institutionId).orElseThrow();
        List<AttendanceFlag> raised = new ArrayList<>();
        int evaluated = 0;
        for (Cohort cohort : cohortRepository.findByInstitution(institution)) {
            if (!cohort.isActive()) continue;
            CohortData data = tx.execute(s -> load(cohort, now));
            for (CohortEnrollment enrollment : data.enrollments()) {
                List<AttendanceFlag> created = tx.execute(s -> evaluate(enrollment.getId(), data, now));
                if (created == null) continue;
                evaluated++;
                raised.addAll(created);
            }
        }
        int notified = raised.isEmpty() ? 0 : announce(institutionId, now.toLocalDate(), raised);
        return new RunResult(evaluated, raised.size(), notified);
    }

    // ── Loading a cohort's window once ─────────────────────────────────────────

    private record CohortData(Cohort cohort, List<CohortEnrollment> enrollments, List<Session> sessions,
                              Map<Long, Map<Long, AttendanceStatus>> classStatus,
                              List<ResumptionSession> days, Map<Long, Map<Long, AttendanceStatus>> dayStatus) {}

    private CohortData load(Cohort cohort, LocalDateTime now) {
        LocalDateTime since = now.minusDays(windowDays);
        List<CohortEnrollment> enrollments = enrollmentRepository.findByCohortAndIsActiveTrue(cohort);
        List<Session> sessions = sessionRepository.findEndedSince(cohort.getId(), since, now);
        Map<Long, Map<Long, AttendanceStatus>> classStatus = new HashMap<>();
        if (!sessions.isEmpty()) {
            for (AttendanceRecord r : recordRepository.findBySessions(sessions)) {
                classStatus.computeIfAbsent(r.getSession().getId(), k -> new HashMap<>())
                        .put(r.getStudent().getId(), r.getStatus());
            }
        }
        List<ResumptionSession> days = resumptionSessionRepository.findEndedSince(cohort.getId(), since.toLocalDate(), now);
        Map<Long, Map<Long, AttendanceStatus>> dayStatus = new HashMap<>();
        if (!days.isEmpty()) {
            for (ResumptionAttendanceRecord r : resumptionRecordRepository.findBySessions(days)) {
                dayStatus.computeIfAbsent(r.getResumptionSession().getId(), k -> new HashMap<>())
                        .put(r.getStudent().getId(), r.getEffectiveStatus());
            }
        }
        return new CohortData(cohort, enrollments, sessions, classStatus, days, dayStatus);
    }

    // ── One student in one cohort ──────────────────────────────────────────────

    /** The pattern found for one key, or empty when it isn't there; null when there's too little data. */
    private record Finding(boolean present, String metrics) {}

    // Returns the flags newly raised, or null when the student wasn't evaluated.
    private List<AttendanceFlag> evaluate(Long enrollmentId, CohortData data, LocalDateTime now) {
        CohortEnrollment enrollment = enrollmentRepository.lockById(enrollmentId).orElse(null);
        if (enrollment == null || !enrollment.isActive()) return null;
        User student = enrollment.getStudent();
        if (student.getConsentWithdrawnAt() != null && !student.isConsentGiven()) return null;
        LocalDateTime enrolledAt = enrollment.getEnrolledAt();

        Map<String, AttendanceFlag> open = flagRepository.findUnresolved(student.getId(), data.cohort().getId()).stream()
                .collect(Collectors.toMap(f -> key(f.getSubject(), f.getFlagType()), Function.identity(), (a, b) -> a));
        List<AttendanceFlag> created = new ArrayList<>();

        // Per subject first (PRD 13.3).
        Map<Long, Subject> subjects = new LinkedHashMap<>();
        Map<Long, List<Boolean>> attendedBySubject = new LinkedHashMap<>(); // in session order
        for (Session s : data.sessions()) {
            if (enrolledAt != null && enrolledAt.isAfter(s.getCreatedAt())) continue;
            AttendanceStatus status = data.classStatus().getOrDefault(s.getId(), Map.of()).get(student.getId());
            if (status == AttendanceStatus.PENDING_BIOMETRIC) continue;
            subjects.putIfAbsent(s.getSubject().getId(), s.getSubject());
            attendedBySubject.computeIfAbsent(s.getSubject().getId(), k -> new ArrayList<>())
                    .add(status != null && status.countsAsAttended());
        }
        for (Map.Entry<Long, List<Boolean>> e : attendedBySubject.entrySet()) {
            Subject subject = subjects.get(e.getKey());
            List<Boolean> attended = e.getValue();
            apply(open, created, data.cohort(), student, subject, AtRiskFlagType.LOW_ATTENDANCE, lowAttendance(attended), now);
            apply(open, created, data.cohort(), student, subject, AtRiskFlagType.CONSECUTIVE_ABSENCES, missedInARow(attended), now);
        }

        // Cohort-wide: a roll-up of the subject flags whose pattern is present.
        int withSessions = attendedBySubject.size();
        Finding several = null;
        if (withSessions >= 2) {
            long flagged = open.values().stream()
                    .filter(f -> f.getSubject() != null && f.isStillPresent()
                            && attendedBySubject.containsKey(f.getSubject().getId()))
                    .map(f -> f.getSubject().getId()).distinct().count();
            boolean present = flagged >= 2 && flagged * 2 >= withSessions;
            several = new Finding(present, "{\"flaggedSubjects\":" + flagged + ",\"subjectsWithSessions\":" + withSessions + "}");
        }
        apply(open, created, data.cohort(), student, null, AtRiskFlagType.SEVERAL_SUBJECTS, several, now);

        // Cohort-wide: daily resumption check-in.
        int days = 0, checkedIn = 0;
        for (ResumptionSession day : data.days()) {
            if (enrolledAt != null && enrolledAt.toLocalDate().isAfter(day.getResumptionDate())) continue;
            AttendanceStatus status = data.dayStatus().getOrDefault(day.getId(), Map.of()).get(student.getId());
            if (status == AttendanceStatus.PENDING_BIOMETRIC) continue;
            days++;
            if (status != null && status.countsAsAttended()) checkedIn++;
        }
        Finding daily = days < minDailyDays ? null : new Finding(below(checkedIn, days),
                "{\"checkedIn\":" + checkedIn + ",\"days\":" + days + ",\"ratePercent\":" + percent(checkedIn, days)
                        + ",\"windowDays\":" + windowDays + "}");
        apply(open, created, data.cohort(), student, null, AtRiskFlagType.LOW_DAILY_CHECK_IN, daily, now);
        return created;
    }

    private Finding lowAttendance(List<Boolean> attended) {
        int eligible = attended.size();
        if (eligible < minSessions) return null;
        int count = (int) attended.stream().filter(Boolean::booleanValue).count();
        return new Finding(below(count, eligible), "{\"attended\":" + count + ",\"eligible\":" + eligible
                + ",\"ratePercent\":" + percent(count, eligible) + ",\"windowDays\":" + windowDays + "}");
    }

    private Finding missedInARow(List<Boolean> attended) {
        int eligible = attended.size();
        if (eligible < streak) return null;
        int run = 0;
        for (int i = eligible - 1; i >= 0 && !attended.get(i); i--) run++;
        return new Finding(run >= streak, "{\"missedInARow\":" + run + ",\"eligible\":" + eligible
                + ",\"windowDays\":" + windowDays + "}");
    }

    // Below the minimum rate, not at it.
    private boolean below(int attended, int eligible) {
        return (long) attended * 100 < (long) minRate * eligible;
    }

    private static int percent(int part, int whole) {
        return whole == 0 ? 0 : (int) Math.round(part * 100.0 / whole);
    }

    // Records the finding on the open flag for this key, or raises a new one.
    private void apply(Map<String, AttendanceFlag> open, List<AttendanceFlag> created, Cohort cohort, User student,
                       Subject subject, AtRiskFlagType type, Finding finding, LocalDateTime now) {
        if (finding == null) return; // too little data: not evaluated
        String key = key(subject, type);
        AttendanceFlag existing = open.get(key);
        if (existing != null) {
            existing.setStillPresent(finding.present());
            existing.setLastCheckedAt(now);
            existing.setTriggerMetrics(finding.metrics());
            flagRepository.save(existing);
            return;
        }
        if (!finding.present()) return;
        AttendanceFlag flag = new AttendanceFlag();
        flag.setInstitution(cohort.getInstitution());
        flag.setStudent(student);
        flag.setCohort(cohort);
        flag.setSubject(subject);
        flag.setFlagType(type);
        flag.setTriggerMetrics(finding.metrics());
        flag.setDetectedAt(now);
        flag.setLastCheckedAt(now);
        AttendanceFlag saved = flagRepository.save(flag);
        open.put(key, saved);
        created.add(saved);
        auditLogService.log(null, "SYSTEM", AuditAction.CREATE, "AttendanceFlag", saved.getPublicId(), null,
                "{\"type\":\"" + type + "\",\"student\":\"" + student.getPublicId() + "\",\"cohort\":\""
                        + cohort.getPublicId() + "\",\"subject\":" + (subject == null ? "null" : "\"" + subject.getPublicId() + "\"")
                        + "}");
    }

    private static String key(Subject subject, AtRiskFlagType type) {
        return (subject == null ? "-" : subject.getId().toString()) + ":" + type;
    }

    // ── Telling people, once per recipient per night ───────────────────────────

    // Subject flags: the subject's facilitators in that cohort and holders of
    // VIEW_AT_RISK_FLAGS covering the cohort. Cohort-wide flags: admins only
    // (those holders and the institution's owners).
    private int announce(Long institutionId, LocalDate night, List<AttendanceFlag> raised) {
        Set<Long> admins = new HashSet<>(membershipRepository.findActiveUserIdsWithRole(institutionId, Role.ADMIN));
        List<Long> owners = membershipRepository.findActiveUserIdsWithRole(institutionId, Role.SUPER_ADMIN);
        Map<Long, List<Long>> holdersByCohort = new HashMap<>();
        Map<String, List<Long>> facilitatorsBySubject = new HashMap<>();
        Map<Long, Set<Long>> students = new HashMap<>();
        Map<Long, Set<String>> cohortNames = new HashMap<>();

        for (AttendanceFlag f : raised) {
            Long cohortId = f.getCohort().getId();
            Set<Long> recipients = new HashSet<>(holdersByCohort.computeIfAbsent(cohortId, id ->
                    flagRepository.findPermissionHolders(institutionId, Permission.VIEW_AT_RISK_FLAGS, List.of(id))
                            .stream().filter(admins::contains).toList()));
            if (f.getSubject() == null) {
                recipients.addAll(owners);
            } else {
                recipients.addAll(facilitatorsBySubject.computeIfAbsent(cohortId + ":" + f.getSubject().getId(),
                        k -> facilitatorCohortRepository.findActiveFacilitatorIds(cohortId, f.getSubject().getId())));
            }
            recipients.remove(f.getStudent().getId());
            for (Long r : recipients) {
                students.computeIfAbsent(r, k -> new HashSet<>()).add(f.getStudent().getId());
                cohortNames.computeIfAbsent(r, k -> new TreeSet<>()).add(f.getCohort().getName());
            }
        }
        if (students.isEmpty()) return 0;
        Map<Long, AttendanceFlaggedEvent.Summary> summaries = new HashMap<>();
        students.forEach((r, s) -> summaries.put(r, new AttendanceFlaggedEvent.Summary(s.size(), List.copyOf(cohortNames.get(r)))));
        domainEvents.publish(new AttendanceFlaggedEvent(institutionId, night, summaries));
        return summaries.size();
    }
}
