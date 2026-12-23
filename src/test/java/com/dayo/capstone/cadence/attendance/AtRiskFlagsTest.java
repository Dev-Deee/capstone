package com.dayo.capstone.cadence.attendance;

import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagStatus;
import com.dayo.capstone.cadence.attendance.enums.AtRiskFlagType;
import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.enums.VerificationMethod;
import com.dayo.capstone.cadence.attendance.model.AttendanceFlag;
import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionAttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionSession;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.repository.AttendanceFlagRepository;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.ResumptionAttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.service.AtRiskDetectionService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.model.FacilitatorCohort;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** PRD Sections 4.1, 13.3, 14 and 18: B1 at-risk attendance flags. */
class AtRiskFlagsTest extends IntegrationTestBase {

    @Autowired AtRiskDetectionService detection;
    @Autowired AttendanceFlagRepository flags;
    @Autowired AttendanceRecordRepository records;
    @Autowired ResumptionAttendanceRecordRepository resumptionRecords;
    @Autowired CohortEnrollmentRepository enrollments;
    @Autowired FacilitatorCohortRepository facilitatorCohorts;
    @Autowired JdbcTemplate jdbc;

    Institution inst;
    Cohort cohort, otherCohort;
    Subject maths, physics, history;
    User owner, facilitator, wideAdmin, scopedAdmin, otherScopedAdmin, plainAdmin;
    LocalDateTime now;

    @BeforeEach
    void setUp() {
        now = LocalDateTime.now();
        inst = institution(unique("Flag College"));
        cohort = cohort(inst);
        otherCohort = cohort(inst);
        maths = subject(inst);
        physics = subject(inst);
        history = subject(inst);
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        facilitator = user("fac");
        member(facilitator, inst, Role.FACILITATOR);
        teach(facilitator, cohort, maths);
        wideAdmin = admin("wide", null);
        scopedAdmin = admin("scoped", cohort);
        otherScopedAdmin = admin("otherScoped", otherCohort);
        plainAdmin = user("plainAdmin");
        member(plainAdmin, inst, Role.ADMIN);
        grant(plainAdmin, inst, Permission.VIEW_INSTITUTION_ANALYTICS);
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private User admin(String label, Cohort scope) {
        User u = user(label);
        member(u, inst, Role.ADMIN);
        grant(u, inst, scope, Permission.VIEW_AT_RISK_FLAGS);
        return u;
    }

    private void teach(User fac, Cohort c, Subject s) {
        FacilitatorCohort fc = new FacilitatorCohort();
        fc.setFacilitator(fac);
        fc.setCohort(c);
        fc.setSubject(s);
        fc.setAssignedAt(LocalDateTime.now().minusDays(60));
        facilitatorCohorts.save(fc);
    }

    private User student(Cohort c, LocalDateTime enrolledAt) {
        User s = user("student");
        member(s, inst, Role.STUDENT);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(s);
        e.setCohort(c);
        e.setEnrolledAt(enrolledAt);
        enrollments.save(e);
        return s;
    }

    // A student in a cohort of their own, so no one else's sessions count for them.
    private User student() {
        return student(cohort(inst), now.minusDays(60));
    }

    private Cohort cohortOf(User student) {
        return enrollments.findAll().stream().filter(e -> e.getStudent().getId().equals(student.getId()))
                .findFirst().orElseThrow().getCohort();
    }

    private void history(User student, Subject subject, String pattern) {
        history(student, cohortOf(student), subject, pattern);
    }

    private void days(User student, String pattern) {
        days(student, cohortOf(student), pattern);
    }

    // Everyone else in the cohort attended (so a shared cohort's sessions don't count against them).
    private List<User> others(Cohort c, User student) {
        return enrollments.findByCohortAndIsActiveTrue(c).stream().map(CohortEnrollment::getStudent)
                .filter(u -> !u.getId().equals(student.getId())).toList();
    }

    /** An ended class session {@code daysAgo} days back. */
    private Session ended(Cohort c, Subject s, int daysAgo) {
        Session session = session(c, s, facilitator);
        LocalDateTime at = now.minusDays(daysAgo);
        jdbc.update("UPDATE session SET created_at = ?, closed_at = ?, is_open = false WHERE id = ?",
                Timestamp.valueOf(at), Timestamp.valueOf(at.plusHours(1)), session.getId());
        return sessionRepository.findById(session.getId()).orElseThrow();
    }

    private void mark(Session session, User student, AttendanceStatus status) {
        AttendanceRecord r = new AttendanceRecord();
        r.setSession(session);
        r.setStudent(student);
        r.setStatus(status);
        r.setVerificationMethod(VerificationMethod.CODE);
        r.setSubmittedAt(session.getCreatedAt());
        records.save(r);
    }

    /**
     * Sessions of {@code subject} in {@code cohort}, oldest first, one per day
     * ending yesterday; 'P' present, 'L' late, 'A' absent (override), '-' no
     * record, 'B' pending biometric.
     */
    private void history(User student, Cohort c, Subject subject, String pattern) {
        int n = pattern.length();
        for (int i = 0; i < n; i++) {
            Session s = ended(c, subject, n - i);
            for (User other : others(c, student)) mark(s, other, AttendanceStatus.PRESENT);
            switch (pattern.charAt(i)) {
                case 'P' -> mark(s, student, AttendanceStatus.PRESENT);
                case 'L' -> mark(s, student, AttendanceStatus.LATE);
                case 'A' -> mark(s, student, AttendanceStatus.ABSENT);
                case 'B' -> mark(s, student, AttendanceStatus.PENDING_BIOMETRIC);
                default -> { }
            }
        }
    }

    /** Daily resumption days for the cohort, ending yesterday; 'P' checked in, '-' not. */
    private void days(User student, Cohort c, String pattern) {
        int n = pattern.length();
        for (int i = 0; i < n; i++) {
            ResumptionSession day = resumptionSession(c, LocalDate.now().minusDays(n - i));
            jdbc.update("UPDATE resumption_session SET closed_at = ?, is_open = false WHERE id = ?",
                    Timestamp.valueOf(now.minusDays(n - i).plusHours(1)), day.getId());
            for (User other : others(c, student)) checkIn(day, other, now.minusDays(n - i));
            if (pattern.charAt(i) == 'P') checkIn(day, student, now.minusDays(n - i));
        }
    }

    private void checkIn(ResumptionSession day, User student, LocalDateTime at) {
        ResumptionAttendanceRecord r = new ResumptionAttendanceRecord();
        r.setResumptionSession(day);
        r.setStudent(student);
        r.setCheckedInAt(at);
        resumptionRecords.save(r);
    }

    private AtRiskDetectionService.RunResult run() {
        return detection.runInstitution(inst.getId(), now);
    }

    private List<AttendanceFlag> flagsOf(User student) {
        return flags.findAll().stream().filter(f -> f.getStudent().getId().equals(student.getId())).toList();
    }

    private Set<String> typesOf(User student) {
        return Set.copyOf(jdbc.queryForList("SELECT CONCAT(f.flag_type, CASE WHEN s.name IS NULL THEN '' ELSE CONCAT('@', s.name) END) "
                + "FROM attendance_flag f LEFT JOIN subject s ON s.id = f.subject_id WHERE f.student_id = ?",
                String.class, student.getId()));
    }

    private Set<Long> notified() {
        return Set.copyOf(jdbc.queryForList("SELECT recipient_id FROM notification WHERE type = 'AT_RISK_FLAG_RAISED' "
                + "AND institution_id = ?", Long.class, inst.getId()));
    }

    private int notificationCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type = 'AT_RISK_FLAG_RAISED' "
                + "AND institution_id = ?", Integer.class, inst.getId());
    }

    private void awaitNotified(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (notified().size() < expected) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("expected " + expected + ", got " + notified());
            Thread.sleep(50);
        }
        Thread.sleep(300);
    }

    private Set<Long> ids(User... users) {
        return Arrays.stream(users).map(User::getId).collect(Collectors.toSet());
    }

    // ── Rules ──────────────────────────────────────────────────────────────────

    @Test
    void lowAttendanceIsBelowSeventyFivePercentOfAtLeastFourSessions() {
        User atLine = student();
        history(atLine, maths, "PP-P");           // 3 of 4 = 75%: not below
        User under = student();
        history(under, maths, "P-PP-");           // 3 of 5 = 60%
        User tooFew = student();
        history(tooFew, maths, "P--");            // 3 sessions: too little data for the rate
        User late = student();
        history(late, maths, "LLLP");             // late counts as attended
        run();
        assertThat(typesOf(atLine)).isEmpty();
        assertThat(typesOf(under)).containsExactly("LOW_ATTENDANCE@" + maths.getName());
        assertThat(flagsOf(under).getFirst().getTriggerMetrics())
                .isEqualTo("{\"attended\":3,\"eligible\":5,\"ratePercent\":60,\"windowDays\":28}");
        assertThat(typesOf(tooFew)).doesNotContain("LOW_ATTENDANCE@" + maths.getName());
        assertThat(typesOf(late)).isEmpty();
    }

    @Test
    void threeMissedInARowIsAFlagTwoIsNot() {
        User three = student();
        history(three, maths, "PPPPP---");
        User two = student();
        history(two, maths, "PPPPPP--");
        User broken = student();
        history(broken, maths, "PPPPPPPP--P-");     // 9 of 12 = 75%, last run of 1
        User overridden = student();
        history(overridden, maths, "PPPPPPAA-");  // an ABSENT override is a miss
        run();
        assertThat(typesOf(three)).contains("CONSECUTIVE_ABSENCES@" + maths.getName());
        assertThat(typesOf(two)).isEmpty();
        assertThat(typesOf(broken)).isEmpty();
        assertThat(typesOf(overridden)).contains("CONSECUTIVE_ABSENCES@" + maths.getName());
    }

    @Test
    void sessionsBeforeEnrolmentOutsideTheWindowStillOpenOrPendingBiometricDontCount() {
        // Enrolled 3 days ago: the five earlier missed sessions aren't theirs.
        User joiner = student(cohort(inst), now.minusDays(3).minusHours(2));
        history(joiner, maths, "-----PP");
        // Missed sessions older than the 28-day window.
        User old = student();
        for (int d = 40; d > 30; d--) ended(cohortOf(old), maths, d);
        history(old, maths, "PPPP");
        // Pending fingerprints aren't absences.
        User pending = student();
        history(pending, maths, "PBBBP");
        // A session still running isn't eligible.
        User open = student();
        history(open, maths, "-PPP");                     // 3 of 4 = 75%; counting the open one would make 60%
        session(cohortOf(open), maths, facilitator);
        run();
        assertThat(typesOf(joiner)).isEmpty();
        assertThat(typesOf(old)).isEmpty();
        assertThat(typesOf(pending)).isEmpty();
        assertThat(typesOf(open)).isEmpty();
    }

    @Test
    void inactiveEnrolmentsAndWithdrawnConsentAreNotEvaluated() {
        User left = student();
        history(left, maths, "-----");
        CohortEnrollment e = enrollments.findByStudentAndCohort(left, cohortOf(left)).orElseThrow();
        e.setActive(false);
        enrollments.save(e);
        User withdrawn = student();
        history(withdrawn, maths, "-----");
        withdrawn.setConsentGiven(false);
        withdrawn.setConsentWithdrawnAt(now.minusDays(1));
        userRepository.save(withdrawn);
        User control = student();
        history(control, maths, "-----");
        run();
        assertThat(typesOf(left)).isEmpty();
        assertThat(typesOf(withdrawn)).isEmpty();
        assertThat(typesOf(control)).isNotEmpty();
    }

    @Test
    void perSubjectFirstEverySessionOfOneSubjectAndNoneOfAnotherFlagsThatSubjectOnly() {
        // PRD 13.3: 50% overall, but the pattern is all in physics.
        User s = student();
        history(s, maths, "PPPPPP");
        history(s, physics, "------");
        run();
        assertThat(typesOf(s)).containsExactlyInAnyOrder(
                "LOW_ATTENDANCE@" + physics.getName(), "CONSECUTIVE_ABSENCES@" + physics.getName());
    }

    @Test
    void severalSubjectsRollsUpSubjectFlagsInTwoOrMoreAndAtLeastHalf() {
        User twoOfThree = student();
        history(twoOfThree, maths, "PP----");
        history(twoOfThree, physics, "P-P---");
        history(twoOfThree, history, "PPPPPP");
        // Only one flagged subject of two: no roll-up, whatever the raw numbers.
        User oneOfTwo = student();
        history(oneOfTwo, maths, "------");
        history(oneOfTwo, physics, "PPPPPP");
        // Two flagged subjects, but fewer than half of five.
        User twoOfFive = student();
        history(twoOfFive, maths, "PP----");
        history(twoOfFive, physics, "PP----");
        history(twoOfFive, history, "PPPPPP");
        history(twoOfFive, subject(inst), "PPPPPP");
        history(twoOfFive, subject(inst), "PPPPPP");
        run();
        assertThat(typesOf(twoOfThree)).contains("SEVERAL_SUBJECTS");
        AttendanceFlag rollUp = flagsOf(twoOfThree).stream()
                .filter(f -> f.getFlagType() == AtRiskFlagType.SEVERAL_SUBJECTS).findFirst().orElseThrow();
        assertThat(rollUp.getSubject()).isNull();
        assertThat(rollUp.getTriggerMetrics()).isEqualTo("{\"flaggedSubjects\":2,\"subjectsWithSessions\":3}");
        assertThat(typesOf(oneOfTwo)).doesNotContain("SEVERAL_SUBJECTS");
        assertThat(typesOf(twoOfFive)).contains("LOW_ATTENDANCE@" + maths.getName(), "LOW_ATTENDANCE@" + physics.getName())
                .doesNotContain("SEVERAL_SUBJECTS");
    }

    @Test
    void lowDailyCheckInIsBelowSeventyFivePercentOfAtLeastFiveDays() {
        User low = student();
        days(low, "PP-P-");                       // 3 of 5 = 60%
        User fine = student();
        days(fine, "PPP-P");                      // 4 of 5 = 80%
        run();
        assertThat(typesOf(low)).containsExactly("LOW_DAILY_CHECK_IN");
        assertThat(typesOf(fine)).isEmpty();
    }

    @Test
    void lowDailyCheckInNeedsFiveDays() {
        User fourDays = student();
        days(fourDays, "----");
        run();
        assertThat(typesOf(fourDays)).isEmpty();
    }

    // ── One open flag per key; stays open until a person resolves it ───────────

    @Test
    void aFlagStaysOpenRecordsWhetherThePatternIsStillThereAndIsNeverDuplicated() {
        User s = student();
        history(s, maths, "P-P--");
        run();
        AttendanceFlag first = flagsOf(s).stream()
                .filter(f -> f.getFlagType() == AtRiskFlagType.LOW_ATTENDANCE).findFirst().orElseThrow();
        assertThat(first.isStillPresent()).isTrue();

        run();                                             // a rerun adds nothing
        assertThat(flagsOf(s)).hasSize(1);                 // LOW_ATTENDANCE (the last run of misses is only 2)

        // Attends the next seven (9 of 12 = 75%): the pattern ends, the flag stays open.
        for (int i = 0; i < 7; i++) {
            Session next = session(cohortOf(s), maths, facilitator);
            jdbc.update("UPDATE session SET closed_at = ?, is_open = false WHERE id = ?",
                    Timestamp.valueOf(now.minusMinutes(5)), next.getId());
            mark(next, s, AttendanceStatus.PRESENT);
        }
        run();
        AttendanceFlag after = flags.findById(first.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(AtRiskFlagStatus.OPEN);
        assertThat(after.isStillPresent()).isFalse();
        assertThat(after.getTriggerMetrics()).contains("\"attended\":9,\"eligible\":12");

        // Misses a run again while it's still open: back to present, no new flag.
        for (int i = 0; i < 4; i++) ended(cohortOf(s), maths, 0);
        run();
        assertThat(flags.findById(first.getId()).orElseThrow().isStillPresent()).isTrue();
        assertThat(flagsOf(s).stream().filter(f -> f.getFlagType() == AtRiskFlagType.LOW_ATTENDANCE)).hasSize(1);
    }

    @Test
    void aNewFlagFollowsOnlyAResolvedOne() {
        User s = student();
        history(s, maths, "-----");
        run();
        AttendanceFlag first = flagsOf(s).stream()
                .filter(f -> f.getFlagType() == AtRiskFlagType.LOW_ATTENDANCE).findFirst().orElseThrow();
        Resp resolved = call("POST", "/api/attendance/at-risk-flags/" + first.getPublicId() + "/resolve",
                Map.of("note", "Spoke to the student"), tokenIn(owner, inst));
        assertThat(resolved.status()).isEqualTo(200);
        run();
        List<AttendanceFlag> low = flagsOf(s).stream().filter(f -> f.getFlagType() == AtRiskFlagType.LOW_ATTENDANCE).toList();
        assertThat(low).hasSize(2);
        assertThat(low).extracting(AttendanceFlag::getStatus)
                .containsExactlyInAnyOrder(AtRiskFlagStatus.RESOLVED, AtRiskFlagStatus.OPEN);
    }

    // ── Who sees and acts ──────────────────────────────────────────────────────

    @Test
    void eachPersonSeesOnlyTheFlagsTheirRoleAllows() {
        User mathsGap = student(cohort, now.minusDays(60));
        User physicsGap = student(cohort, now.minusDays(60));
        User checkIn = student(cohort, now.minusDays(60));
        User elsewhere = student(otherCohort, now.minusDays(60));
        history(mathsGap, cohort, maths, "PPPP-----");      // maths flags
        history(physicsGap, cohort, physics, "PPPP-----");  // physics flags (facilitator doesn't teach it)
        days(checkIn, cohort, "-----");                     // cohort-wide
        history(elsewhere, otherCohort, maths, "-----");
        run();

        assertThat(listed(owner)).containsExactlyInAnyOrder(mathsGap.getId(), physicsGap.getId(), checkIn.getId(), elsewhere.getId());
        assertThat(listed(wideAdmin)).containsExactlyInAnyOrder(mathsGap.getId(), physicsGap.getId(), checkIn.getId(), elsewhere.getId());
        assertThat(listed(scopedAdmin)).containsExactlyInAnyOrder(mathsGap.getId(), physicsGap.getId(), checkIn.getId());
        assertThat(listed(otherScopedAdmin)).containsExactly(elsewhere.getId());
        // A facilitator: only the subject they teach in that cohort, never cohort-wide flags.
        assertThat(listed(facilitator)).containsExactly(mathsGap.getId());
        assertThat(listed(plainAdmin)).isEmpty();

        // A hidden flag is a 404; a student can't use the endpoint at all.
        AttendanceFlag physicsFlag = flagsOf(physicsGap).getFirst();
        assertThat(get("/api/attendance/at-risk-flags/" + physicsFlag.getPublicId(), tokenIn(facilitator, inst)).status())
                .isEqualTo(404);
        assertThat(get("/api/attendance/at-risk-flags", tokenIn(mathsGap, inst)).status()).isEqualTo(403);

        // Another institution's owner gets a 404.
        Institution other = institution(unique("Other College"));
        User otherOwner = user("otherOwner");
        member(otherOwner, other, Role.SUPER_ADMIN);
        assertThat(get("/api/attendance/at-risk-flags/" + physicsFlag.getPublicId(), tokenIn(otherOwner, other)).status())
                .isEqualTo(404);
        assertThat(get("/api/attendance/at-risk-flags", tokenIn(otherOwner, other)).body().toString()).isEqualTo("[]");

        // Filters.
        Resp filtered = get("/api/attendance/at-risk-flags?subjectPublicId=" + physics.getPublicId() + "&status=OPEN",
                tokenIn(owner, inst));
        assertThat(filtered.status()).isEqualTo(200);
        assertThat(filtered.body().toString()).contains(physicsGap.getPublicId().toString()).doesNotContain(mathsGap.getPublicId().toString());
    }

    private Set<Long> listed(User viewer) {
        Resp r = get("/api/attendance/at-risk-flags", tokenIn(viewer, inst));
        assertThat(r.status()).isEqualTo(200);
        return flags.findAll().stream()
                .filter(f -> f.getInstitution().getId().equals(inst.getId()))
                .filter(f -> r.body().toString().contains(f.getPublicId().toString()))
                .map(f -> f.getStudent().getId())
                .collect(Collectors.toSet());
    }

    @Test
    void acknowledgingAndResolvingAreAuditedWithTheStatusesOnly() {
        User s = student(cohort, now.minusDays(60));
        history(s, cohort, maths, "PPPP-----");
        run();
        AttendanceFlag flag = flagsOf(s).stream()
                .filter(f -> f.getFlagType() == AtRiskFlagType.LOW_ATTENDANCE).findFirst().orElseThrow();
        String token = tokenIn(facilitator, inst);
        String base = "/api/attendance/at-risk-flags/" + flag.getPublicId();

        Resp shown = get(base, token);
        assertThat(shown.status()).isEqualTo(200);
        assertThat(shown.text("summary")).isEqualTo("Attended 4 of 9 sessions in the last 4 weeks (44%)");
        assertThat(shown.text("studentName")).isEqualTo(s.getFullName());

        assertThat(call("POST", base + "/acknowledge", null, token).status()).isEqualTo(200);
        assertThat(call("POST", base + "/acknowledge", null, token).status()).isEqualTo(400);
        Resp resolved = call("POST", base + "/resolve", Map.of("note", "Family emergency; back next week"), token);
        assertThat(resolved.status()).isEqualTo(200);
        assertThat(resolved.text("status")).isEqualTo("RESOLVED");
        assertThat(resolved.text("note")).isEqualTo("Family emergency; back next week");
        assertThat(call("POST", base + "/resolve", null, token).status()).isEqualTo(400);
        assertThat(call("POST", base + "/resolve", Map.of("note", "x".repeat(1001)), tokenIn(owner, inst)).status())
                .isEqualTo(400);

        List<String> audit = jdbc.queryForList("SELECT CONCAT(before_state, ' -> ', after_state) FROM audit_log "
                + "WHERE entity_type = 'AttendanceFlag' AND action = 'UPDATE' AND entity_public_id = ? "
                + "AND actor_public_id = ? ORDER BY id", String.class,
                flag.getPublicId().toString(), facilitator.getPublicId().toString());
        assertThat(audit).containsExactly("{\"status\":\"OPEN\"} -> {\"status\":\"ACKNOWLEDGED\"}",
                "{\"status\":\"ACKNOWLEDGED\"} -> {\"status\":\"RESOLVED\"}");
        Integer withNote = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_public_id = ? "
                + "AND (before_state LIKE '%Family%' OR after_state LIKE '%Family%')", Integer.class, flag.getPublicId().toString());
        assertThat(withNote).isZero();
        Integer created = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_public_id = ? AND action = 'CREATE'",
                Integer.class, flag.getPublicId().toString());
        assertThat(created).isEqualTo(1);
    }

    // ── Notifications ──────────────────────────────────────────────────────────

    @Test
    void oneNotificationPerRecipientPerNightSubjectFlagsToFacilitatorsAndHoldersCohortWideToAdminsOnly() throws Exception {
        User a = student(cohort, now.minusDays(60));
        User b = student(cohort, now.minusDays(60));
        User c = student(cohort, now.minusDays(60));
        User d = student(cohort, now.minusDays(60));
        history(a, cohort, maths, "PPPP-----");
        history(b, cohort, maths, "PPPP-----");
        days(c, cohort, "-----");
        run();
        // Maths flags: the maths facilitator and holders covering the cohort.
        // The cohort-wide flag: holders and the owner. Never the other cohort's
        // holder or an admin without the permission.
        awaitNotified(4);
        assertThat(notified()).containsExactlyInAnyOrderElementsOf(ids(facilitator, wideAdmin, scopedAdmin, owner));
        assertThat(notificationCount()).isEqualTo(4);
        String toFacilitator = jdbc.queryForObject("SELECT body FROM notification WHERE type = 'AT_RISK_FLAG_RAISED' "
                + "AND recipient_id = ?", String.class, facilitator.getId());
        assertThat(toFacilitator).isEqualTo("2 students in " + cohort.getName()
                + " have a new attendance pattern worth a look. Open the list to see who and why.");
        String toScoped = jdbc.queryForObject("SELECT body FROM notification WHERE type = 'AT_RISK_FLAG_RAISED' "
                + "AND recipient_id = ?", String.class, scopedAdmin.getId());
        assertThat(toScoped).startsWith("3 students in ");
        String toOwner = jdbc.queryForObject("SELECT link_route FROM notification WHERE type = 'AT_RISK_FLAG_RAISED' "
                + "AND recipient_id = ?", String.class, owner.getId());
        assertThat(toOwner).isEqualTo("/dashboard/super-admin/at-risk");

        // A new flag later the same night: still one notification each.
        history(d, cohort, physics, "PPPP-----");
        AtRiskDetectionService.RunResult again = run();
        assertThat(again.raised()).isGreaterThan(0);
        Thread.sleep(800);
        assertThat(notificationCount()).isEqualTo(4);
    }
}
