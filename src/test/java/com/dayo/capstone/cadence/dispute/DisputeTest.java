package com.dayo.capstone.cadence.dispute;

import com.dayo.capstone.cadence.assignment.enums.AssignmentStatus;
import com.dayo.capstone.cadence.assignment.enums.GradingType;
import com.dayo.capstone.cadence.assignment.enums.SubmissionStatus;
import com.dayo.capstone.cadence.assignment.enums.SubmissionType;
import com.dayo.capstone.cadence.assignment.model.Assignment;
import com.dayo.capstone.cadence.assignment.model.Submission;
import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.enums.VerificationMethod;
import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionSession;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.ResumptionAttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.service.OverrideMonitoringService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.model.FacilitatorCohort;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.dispute.enums.DisputeStatus;
import com.dayo.capstone.cadence.dispute.repository.DisputeRepository;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.dayo.capstone.cadence.security.service.EmailService;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * B2 disputes, approved 24 Dec 2026. Which layer each test covers:
 * <ul>
 *   <li>Everything here runs against the application on H2, so the "one
 *       unresolved dispute per item" tests cover the <b>application layer</b>
 *       (DisputeService's check under the membership lock).</li>
 *   <li>The <b>database layer</b>, the partial unique index in
 *       2026-12-27_disputes.sql, can't run on H2 (no partial indexes).
 *       MigrationConstraintsTest checks the file has it, and the PR shows it
 *       refusing a second unresolved row on Postgres.</li>
 * </ul>
 */
class DisputeTest extends IntegrationTestBase {

    @Autowired DisputeRepository disputes;
    @Autowired AttendanceRecordRepository records;
    @Autowired ResumptionAttendanceRecordRepository resumptionRecords;
    @Autowired CohortEnrollmentRepository enrollments;
    @Autowired FacilitatorCohortRepository facilitatorCohorts;
    @Autowired OverrideMonitoringService monitoring;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean EmailService emailService;

    Institution inst, other;
    Cohort cohort, cohort2;
    Subject subject;
    User owner, facilitator, otherFacilitator, disputeAdmin, plainAdmin, student, student2;

    @BeforeEach
    void setUp() {
        inst = institution(unique("Dispute College"));
        other = institution(unique("Other College"));
        cohort = cohort(inst);
        cohort2 = cohort(inst);
        subject = subject(inst);
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        facilitator = user("fac");
        member(facilitator, inst, Role.FACILITATOR);
        teach(facilitator, cohort);
        otherFacilitator = user("fac2");
        member(otherFacilitator, inst, Role.FACILITATOR);
        teach(otherFacilitator, cohort2);
        disputeAdmin = user("disputeAdmin");
        member(disputeAdmin, inst, Role.ADMIN);
        grant(disputeAdmin, inst, cohort, Permission.MANAGE_DISPUTES);
        plainAdmin = user("plainAdmin");
        member(plainAdmin, inst, Role.ADMIN);
        grant(plainAdmin, inst, Permission.VIEW_AT_RISK_FLAGS);
        student = student("stu", cohort);
        student2 = student("stu2", cohort);
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    private void teach(User f, Cohort c) {
        FacilitatorCohort fc = new FacilitatorCohort();
        fc.setFacilitator(f);
        fc.setCohort(c);
        fc.setSubject(subject);
        fc.setAssignedAt(LocalDateTime.now());
        facilitatorCohorts.save(fc);
    }

    private User student(String label, Cohort c) {
        User s = user(label);
        member(s, inst, Role.STUDENT);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(s);
        e.setCohort(c);
        e.setEnrolledAt(LocalDateTime.now().minusDays(60));
        enrollments.save(e);
        return s;
    }

    /** A class of the facilitator's in {@code cohort} that started and closed {@code daysAgo} days ago. */
    private Session endedClass(int daysAgo) {
        Session s = session(cohort, subject, facilitator);
        s.setCreatedAt(LocalDateTime.now().minusDays(daysAgo).minusHours(1));
        s.setExpiresAt(LocalDateTime.now().minusDays(daysAgo).minusMinutes(30));
        s.setClosedAt(LocalDateTime.now().minusDays(daysAgo));
        s.setOpen(false);
        return sessionRepository.save(s);
    }

    private ResumptionSession endedDay(int daysAgo) {
        ResumptionSession r = resumptionSession(cohort, java.time.LocalDate.now().minusDays(daysAgo));
        r.setExpiresAt(LocalDateTime.now().minusDays(daysAgo).plusHours(1));
        r.setClosedAt(LocalDateTime.now().minusDays(daysAgo).plusHours(1));
        r.setOpen(false);
        return resumptionSessionRepository.save(r);
    }

    private Submission gradedWork(User who, boolean released) {
        Assignment a = new Assignment();
        a.setCohort(cohort);
        a.setSubject(subject);
        a.setFacilitator(facilitator);
        a.setTitle(unique("essay"));
        a.setDeadline(LocalDateTime.now().minusDays(3));
        a.setStatus(AssignmentStatus.OPEN);
        a.setGradingType(GradingType.MARKS);
        a.setMaxMarks(20);
        if (released) a.setGradesReleasedAt(LocalDateTime.now().minusDays(1));
        a = assignmentRepository.save(a);
        Submission s = new Submission();
        s.setAssignment(a);
        s.setStudent(who);
        s.setStatus(SubmissionStatus.REVIEWED);
        s.setSubmissionType(SubmissionType.LINK);
        s.setLinkUrl("https://example.com/" + unique("work"));
        s.setSubmittedAt(LocalDateTime.now().minusDays(4));
        s.setScore(new BigDecimal("11"));
        s.setReviewedBy(facilitator);
        s.setReviewedAt(LocalDateTime.now().minusDays(2));
        return submissionRepository.save(s);
    }

    private Resp raiseClass(User who, Session s, String requested) {
        return call("POST", "/api/disputes", Map.of("kind", "CLASS_ATTENDANCE", "sessionPublicId", s.getPublicId().toString(),
                "requestedStatus", requested, "reason", "I was there: I sat at the back and the code had expired."), tokenIn(who, inst));
    }

    private Set<Long> notifiedOf(String type, String disputeId) {
        return Set.copyOf(jdbc.queryForList("SELECT recipient_id FROM notification WHERE type = ? AND link_public_id = ?",
                Long.class, type, UUID.fromString(disputeId)));
    }

    private Set<Long> await(String type, String disputeId, int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (notifiedOf(type, disputeId).size() < expected) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("expected " + expected + " " + type + ", got " + notifiedOf(type, disputeId));
            Thread.sleep(50);
        }
        Thread.sleep(300);
        return notifiedOf(type, disputeId);
    }

    private static Set<Long> ids(User... users) {
        return Set.copyOf(Arrays.stream(users).map(User::getId).toList());
    }

    private List<String> auditStates(String disputeId) {
        return auditLogRepository.findAll().stream()
                .filter(a -> "Dispute".equals(a.getEntityType()) && disputeId.equals(a.getEntityPublicId()))
                .map(a -> a.getAction() + " " + a.getAfterState()).toList();
    }

    // ── Raising and upholding ───────────────────────────────────────────────

    @Test
    void aMissedClassWithNoRecordCanBeDisputed_andUpholdingMakesAMarkedOverrideThroughTheExistingPath() throws Exception {
        Session s = endedClass(2);
        Resp raised = raiseClass(student, s, "PRESENT");
        assertThat(raised.status()).isEqualTo(201);
        String id = raised.text("publicId");
        assertThat(raised.text("status")).isEqualTo("OPEN");
        assertThat(raised.text("currentValue")).isEqualTo("ABSENT");

        // Reviewers: the owner, the subject's facilitator, the cohort's MANAGE_DISPUTES admin.
        // Not the facilitator of another cohort, an admin without the permission, or the student.
        assertThat(await("DISPUTE_RAISED", id, 3)).isEqualTo(ids(owner, facilitator, disputeAdmin));

        Resp upheld = call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "UPHELD"), tokenIn(facilitator, inst));
        assertThat(upheld.status()).isEqualTo(200);
        assertThat(upheld.text("status")).isEqualTo("RESOLVED");
        assertThat(upheld.text("outcome")).isEqualTo("UPHELD");

        AttendanceRecord r = records.findBySessionAndStudent(s, student).orElseThrow();
        assertThat(r.getStatus()).isEqualTo(AttendanceStatus.PRESENT);
        assertThat(r.getVerificationMethod()).isEqualTo(VerificationMethod.MANUAL_OVERRIDE);
        assertThat(r.getOverriddenBy().getId()).isEqualTo(facilitator.getId());
        assertThat(r.getOverrideDisputeId()).hasToString(id);
        assertThat(r.getOverrideReason()).isEqualTo("Dispute upheld");
        // The record change is the existing OVERRIDE audit row.
        assertThat(auditLogRepository.findAll()).anySatisfy(a -> {
            assertThat(a.getEntityType()).isEqualTo("AttendanceRecord");
            assertThat(a.getEntityPublicId()).isEqualTo(r.getPublicId().toString());
            assertThat(a.getAction().name()).isEqualTo("OVERRIDE");
        });
        // The dispute's own rows: statuses only, never the reason.
        assertThat(auditStates(id)).containsExactly(
                "CREATE {\"kind\":\"CLASS_ATTENDANCE\",\"status\":\"OPEN\"}",
                "APPROVE {\"status\":\"RESOLVED\",\"outcome\":\"UPHELD\"}");
        assertThat(auditLogRepository.findAll()).noneSatisfy(a ->
                assertThat(String.valueOf(a.getAfterState())).contains("sat at the back"));

        // The student hears once, that it was answered; never the outcome, and no
        // separate "attendance updated" notice.
        assertThat(await("DISPUTE_RESOLVED", id, 1)).isEqualTo(ids(student));
        Map<String, Object> note = jdbc.queryForMap("SELECT title, body, link_route FROM notification WHERE type = 'DISPUTE_RESOLVED' AND link_public_id = ?",
                UUID.fromString(id));
        assertThat(note.get("title")).isEqualTo("Your question has been answered");
        assertThat((String) note.get("body")).contains("has been answered").doesNotContainIgnoringCase("present")
                .doesNotContainIgnoringCase("upheld").doesNotContainIgnoringCase("declined");
        assertThat(note.get("link_route")).isEqualTo("/dashboard/student/questions/" + id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type = 'ATTENDANCE_OVERRIDDEN' AND recipient_id = ?",
                Integer.class, student.getId())).isZero();
        // DISPUTE_RESOLVED is an email type by default; the email says no more than the notice.
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(3000)).sendNotification(eq(student.getEmail()), eq("Your question has been answered"), body.capture());
        assertThat(body.getValue()).contains("has been answered").doesNotContainIgnoringCase("present")
                .doesNotContainIgnoringCase("upheld").doesNotContainIgnoringCase("declined");
        // Reviewers get the raise in the app only.
        verify(emailService, never()).sendNotification(eq(facilitator.getEmail()), anyString(), anyString());
    }

    @Test
    void aFacilitatorCantDecline_butCanPassItToAnAdmin_withANoteOnlyAdminsSee() {
        Session s = endedClass(1);
        String id = raiseClass(student, s, "LATE").text("publicId");
        String fac = tokenIn(facilitator, inst);

        Resp decline = call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "NOT_UPHELD", "note", "No."), fac);
        assertThat(decline.status()).isEqualTo(403);

        Resp passed = call("POST", "/api/disputes/" + id + "/pass-to-admin", Map.of("note", "I can't remember this class."), fac);
        assertThat(passed.status()).isEqualTo(200);
        assertThat(passed.text("status")).isEqualTo("IN_REVIEW");
        assertThat(passed.text("adminNote")).isNull();
        assertThat(call("POST", "/api/disputes/" + id + "/pass-to-admin", Map.of("note", "again"), fac).status()).isEqualTo(400);

        assertThat(get("/api/disputes/" + id, tokenIn(student, inst)).text("adminNote")).isNull();
        assertThat(get("/api/disputes/" + id, tokenIn(student, inst)).text("passedToAdminAt")).isNull();
        Resp asAdmin = get("/api/disputes/" + id, tokenIn(disputeAdmin, inst));
        assertThat(asAdmin.text("adminNote")).isEqualTo("I can't remember this class.");
        assertThat(asAdmin.body().get("canDecline").asBoolean()).isTrue();

        // Declining needs a note for the student.
        String admin = tokenIn(disputeAdmin, inst);
        assertThat(call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "NOT_UPHELD"), admin).status()).isEqualTo(400);
        Resp declined = call("POST", "/api/disputes/" + id + "/resolve",
                Map.of("outcome", "NOT_UPHELD", "note", "The code closed at 10:05 and no check-in came in."), admin);
        assertThat(declined.status()).isEqualTo(200);
        assertThat(declined.text("outcome")).isEqualTo("NOT_UPHELD");
        assertThat(records.findBySessionAndStudent(s, student)).isEmpty(); // nothing changed

        Resp mine = get("/api/disputes/" + id, tokenIn(student, inst));
        assertThat(mine.text("resolutionNote")).isEqualTo("The code closed at 10:05 and no check-in came in.");
        assertThat(mine.text("adminNote")).isNull();
        assertThat(auditStates(id)).last().isEqualTo("DENY {\"status\":\"RESOLVED\",\"outcome\":\"NOT_UPHELD\"}");
    }

    @Test
    void theOwnerCanDeclineAndAnAdminOfAnotherCohortOrWithoutThePermissionCantSeeIt() {
        String id = raiseClass(student, endedClass(1), "PRESENT").text("publicId");
        assertThat(get("/api/disputes/" + id, tokenIn(otherFacilitator, inst)).status()).isEqualTo(404);
        assertThat(get("/api/disputes/" + id, tokenIn(plainAdmin, inst)).status()).isEqualTo(404);
        assertThat(get("/api/disputes", tokenIn(plainAdmin, inst)).body()).isEmpty();
        assertThat(get("/api/disputes/" + id, tokenIn(student2, inst)).status()).isEqualTo(404);

        User elsewhere = user("elsewhere");
        member(elsewhere, other, Role.SUPER_ADMIN);
        assertThat(get("/api/disputes/" + id, tokenIn(elsewhere, other)).status()).isEqualTo(404);

        Resp declined = call("POST", "/api/disputes/" + id + "/resolve",
                Map.of("outcome", "NOT_UPHELD", "note", "Checked the register."), tokenIn(owner, inst));
        assertThat(declined.status()).isEqualTo(200);
    }

    // ── What can be raised ──────────────────────────────────────────────────

    @Test
    void theWindowIsFourteenDaysFromTheEndOfTheClass() {
        Resp late = raiseClass(student, endedClass(15), "PRESENT");
        assertThat(late.status()).isEqualTo(400);
        assertThat(late.message()).isEqualTo("You can ask about this for 14 days after the class. That time has passed.");
        assertThat(raiseClass(student, endedClass(13), "PRESENT").status()).isEqualTo(201);
    }

    @Test
    void onlyEndedClassesAfterEnrolment_andOnlyPresentOrLateThatDiffersFromTheRecord() {
        Session running = session(cohort, subject, facilitator);
        assertThat(raiseClass(student, running, "PRESENT").message()).isEqualTo("You can ask about a class once it has ended.");

        Session beforeJoining = endedClass(1);
        User newcomer = user("newcomer");
        member(newcomer, inst, Role.STUDENT);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(newcomer);
        e.setCohort(cohort);
        e.setEnrolledAt(LocalDateTime.now());
        enrollments.save(e);
        assertThat(raiseClass(newcomer, beforeJoining, "PRESENT").status()).isEqualTo(404);

        Session attended = endedClass(1);
        AttendanceRecord r = new AttendanceRecord();
        r.setSession(attended);
        r.setStudent(student);
        r.setStatus(AttendanceStatus.LATE);
        r.setVerificationMethod(VerificationMethod.CODE);
        r.setSubmittedAt(LocalDateTime.now().minusDays(1));
        records.save(r);
        assertThat(raiseClass(student, attended, "LATE").message()).isEqualTo("Your attendance already says that.");
        assertThat(raiseClass(student, attended, "ABSENT").message()).isEqualTo("Say what it should say: Present or Late.");
        assertThat(raiseClass(student, attended, "PRESENT").status()).isEqualTo(201);

        // Another cohort's class, and another institution's.
        Session cohort2Class = session(cohort2, subject, otherFacilitator);
        cohort2Class.setClosedAt(LocalDateTime.now().minusHours(1));
        sessionRepository.save(cohort2Class);
        assertThat(raiseClass(student, cohort2Class, "PRESENT").status()).isEqualTo(404);
    }

    @Test
    void aGradeCanBeDisputedOnceReleased_andUpholdingRegradesWithoutTouchingTheAttemptHistory() {
        Submission unreleased = gradedWork(student, false);
        Resp early = call("POST", "/api/disputes", Map.of("kind", "GRADE", "submissionPublicId", unreleased.getPublicId().toString(),
                "reason", "I answered question 3."), tokenIn(student, inst));
        assertThat(early.message()).isEqualTo("Grades for this assignment haven't been released yet.");

        Submission work = gradedWork(student, true);
        Resp notMine = call("POST", "/api/disputes", Map.of("kind", "GRADE", "submissionPublicId", work.getPublicId().toString(),
                "reason", "Not mine"), tokenIn(student2, inst));
        assertThat(notMine.status()).isEqualTo(404);

        Resp raised = call("POST", "/api/disputes", Map.of("kind", "GRADE", "submissionPublicId", work.getPublicId().toString(),
                "reason", "Question 3 was marked wrong but matches the answer sheet."), tokenIn(student, inst));
        assertThat(raised.status()).isEqualTo(201);
        assertThat(raised.text("currentValue")).isEqualTo("11 out of 20");
        assertThat(raised.text("gradingType")).isEqualTo("MARKS");
        assertThat(raised.text("maxMarks")).isEqualTo("20");
        String id = raised.text("publicId");
        long attempts = jdbc.queryForObject("SELECT COUNT(*) FROM submission_attempt", Long.class);

        Resp upheld = call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "UPHELD", "score", 14,
                "note", "You're right about question 3."), tokenIn(facilitator, inst));
        assertThat(upheld.status()).isEqualTo(200);
        assertThat(submissionRepository.findById(work.getId()).orElseThrow().getScore()).isEqualByComparingTo("14");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submission_attempt", Long.class)).isEqualTo(attempts);
        assertThat(auditLogRepository.findAll()).anySatisfy(a -> {
            assertThat(a.getEntityType()).isEqualTo("SubmissionGrade");
            assertThat(a.getEntityPublicId()).isEqualTo(work.getPublicId().toString());
            assertThat(a.getAfterState()).contains("Dispute upheld");
        });
    }

    @Test
    void aCorrectionTheRegradeRulesRefuseLeavesTheDisputeAndTheGradeAsTheyWere() {
        Submission work = gradedWork(student, true);
        String id = call("POST", "/api/disputes", Map.of("kind", "GRADE", "submissionPublicId", work.getPublicId().toString(),
                "reason", "Question 3."), tokenIn(student, inst)).text("publicId");
        Resp tooHigh = call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "UPHELD", "score", 25), tokenIn(facilitator, inst));
        assertThat(tooHigh.status()).isEqualTo(400);
        assertThat(submissionRepository.findById(work.getId()).orElseThrow().getScore()).isEqualByComparingTo("11");
        assertThat(disputes.findAll()).filteredOn(d -> d.getPublicId().toString().equals(id)).singleElement()
                .satisfies(d -> {
                    assertThat(d.getStatus()).isEqualTo(DisputeStatus.OPEN);
                    assertThat(d.getOutcome()).isNull();
                });
        assertThat(auditStates(id)).hasSize(1);
        assertThat(notifiedOf("DISPUTE_RESOLVED", id)).isEmpty();
    }

    @Test
    void dailyCheckInDisputesAreForAdmins_notFacilitators() {
        ResumptionSession day = endedDay(1);
        Resp raised = call("POST", "/api/disputes", Map.of("kind", "DAILY_CHECK_IN",
                "resumptionSessionPublicId", day.getPublicId().toString(), "requestedStatus", "LATE",
                "reason", "The code screen froze."), tokenIn(student, inst));
        assertThat(raised.status()).isEqualTo(201);
        String id = raised.text("publicId");
        assertThat(get("/api/disputes/" + id, tokenIn(facilitator, inst)).status()).isEqualTo(404);

        Resp upheld = call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "UPHELD"), tokenIn(disputeAdmin, inst));
        assertThat(upheld.status()).isEqualTo(200);
        var r = resumptionRecords.findByResumptionSessionAndStudent(day, student).orElseThrow();
        assertThat(r.getEffectiveStatus()).isEqualTo(AttendanceStatus.LATE);
        assertThat(r.getOverrideDisputeId()).hasToString(id);
    }

    // ── One unresolved dispute per item (application layer) ─────────────────

    @Test
    void oneUnresolvedDisputePerItem_withdrawingAllowsAnother_andAnAnswerIsFinal() {
        Session s = endedClass(1);
        String first = raiseClass(student, s, "PRESENT").text("publicId");
        Resp again = raiseClass(student, s, "PRESENT");
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.message()).isEqualTo("You've already asked about this. You'll be told when it's answered.");
        // Another student's dispute about the same class is a different item.
        assertThat(raiseClass(student2, s, "PRESENT").status()).isEqualTo(201);

        // Only the student, only while unresolved.
        assertThat(call("POST", "/api/disputes/" + first + "/withdraw", null, tokenIn(student2, inst)).status()).isEqualTo(404);
        assertThat(call("POST", "/api/disputes/" + first + "/withdraw", null, tokenIn(student, inst)).text("status")).isEqualTo("WITHDRAWN");
        assertThat(call("POST", "/api/disputes/" + first + "/withdraw", null, tokenIn(student, inst)).status()).isEqualTo(400);

        String second = raiseClass(student, s, "PRESENT").text("publicId");
        call("POST", "/api/disputes/" + second + "/resolve", Map.of("outcome", "NOT_UPHELD", "note", "Register says absent."), tokenIn(owner, inst));
        Resp afterAnswer = raiseClass(student, s, "PRESENT");
        assertThat(afterAnswer.status()).isEqualTo(409);
        assertThat(afterAnswer.message()).isEqualTo("This was already answered, and answers are final.");
        assertThat(call("POST", "/api/disputes/" + second + "/resolve", Map.of("outcome", "UPHELD"), tokenIn(owner, inst)).status()).isEqualTo(400);
    }

    @Test
    void twoConcurrentRaisesForTheSameItemMakeOneDispute() throws Exception {
        Session s = endedClass(1);
        String token = tokenIn(student, inst);
        Map<String, Object> body = Map.of("kind", "CLASS_ATTENDANCE", "sessionPublicId", s.getPublicId().toString(),
                "requestedStatus", "PRESENT", "reason", "Double click");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> { go.await(); return call("POST", "/api/disputes", body, token).status(); }));
        }
        go.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) statuses.add(f.get(20, TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(disputes.findAll()).filteredOn(d -> d.getStudent().getId().equals(student.getId())
                && d.getStatus() == DisputeStatus.OPEN).hasSize(1);
    }

    // For the future GPS purge: records with an unresolved dispute keep their location.
    @Test
    void thePurgeHelpersSeeOnlyUnresolvedDisputes() {
        ResumptionSession day = endedDay(1);
        Session cls = endedClass(1);
        String dayId = call("POST", "/api/disputes", Map.of("kind", "DAILY_CHECK_IN",
                "resumptionSessionPublicId", day.getPublicId().toString(), "requestedStatus", "PRESENT",
                "reason", "Froze."), tokenIn(student, inst)).text("publicId");
        String classId = raiseClass(student, cls, "PRESENT").text("publicId");
        assertThat(disputes.hasUnresolvedForDailyCheckIn(day.getId(), student.getId())).isTrue();
        assertThat(disputes.hasUnresolvedForDailyCheckIn(day.getId(), student2.getId())).isFalse();
        assertThat(disputes.hasUnresolvedForClass(cls.getId(), student.getId())).isTrue();

        call("POST", "/api/disputes/" + dayId + "/withdraw", null, tokenIn(student, inst));
        call("POST", "/api/disputes/" + classId + "/resolve", Map.of("outcome", "NOT_UPHELD", "note", "Checked."), tokenIn(owner, inst));
        assertThat(disputes.hasUnresolvedForDailyCheckIn(day.getId(), student.getId())).isFalse();
        assertThat(disputes.hasUnresolvedForClass(cls.getId(), student.getId())).isFalse();
    }

    // ── Nobody acts on their own ────────────────────────────────────────────

    @Test
    void aFacilitatorWhoIsAlsoAStudentHereCantSeeOrAnswerTheirOwnDispute() {
        User both = user("both");
        member(both, inst, Role.STUDENT, Role.FACILITATOR);
        teach(both, cohort);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(both);
        e.setCohort(cohort);
        e.setEnrolledAt(LocalDateTime.now().minusDays(60));
        enrollments.save(e);
        String id = raiseClass(both, endedClass(1), "PRESENT").text("publicId");
        String token = tokenIn(both, inst);
        assertThat(get("/api/disputes", token).body()).isEmpty();
        assertThat(get("/api/disputes/" + id, token).body().get("canUphold").asBoolean()).isFalse();
        assertThat(call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "UPHELD"), token).status()).isEqualTo(404);
    }

    // ── A4's override rate leaves dispute overrides out ─────────────────────

    @Test
    void overridesFromUpheldDisputesDontCountTowardsTheOverrideRate() {
        Session s = endedClass(1);
        List<User> cls = new ArrayList<>();
        for (int i = 0; i < 20; i++) cls.add(student("cls" + i, cohort));
        for (User u : cls.subList(0, 16)) {
            AttendanceRecord r = new AttendanceRecord();
            r.setSession(s);
            r.setStudent(u);
            r.setStatus(AttendanceStatus.PRESENT);
            r.setVerificationMethod(VerificationMethod.CODE);
            r.setSubmittedAt(LocalDateTime.now());
            records.save(r);
        }
        // The other 4 ask, and the facilitator upholds each: 4 overrides of 20 records (20%).
        String fac = tokenIn(facilitator, inst);
        for (User u : cls.subList(16, 20)) {
            String id = raiseClass(u, s, "PRESENT").text("publicId");
            assertThat(call("POST", "/api/disputes/" + id + "/resolve", Map.of("outcome", "UPHELD"), fac).status()).isEqualTo(200);
        }
        assertThat(records.findBySession(s)).hasSize(20)
                .filteredOn(r -> r.getVerificationMethod() == VerificationMethod.MANUAL_OVERRIDE).hasSize(4)
                .allSatisfy(r -> assertThat(r.getOverrideDisputeId()).isNotNull());
        assertThat(monitoring.evaluate(inst.getId(), facilitator.getId())).as("no flag from dispute overrides").isEmpty();

        // An ordinary override afterwards is an ordinary override again.
        User target = cls.get(16);
        assertThat(call("PUT", "/api/sessions/" + s.getPublicId() + "/attendance/" + target.getPublicId(),
                Map.of("status", "LATE", "reason", "Came back late from the break"), fac).status()).isEqualTo(200);
        assertThat(records.findBySessionAndStudent(s, target).orElseThrow().getOverrideDisputeId()).isNull();
    }
}
