package com.dayo.capstone.cadence.dispute.service;

import com.dayo.capstone.cadence.admin.repository.UserAdminRoleAssignmentRepository;
import com.dayo.capstone.cadence.admin.service.AdminPermissionService;
import com.dayo.capstone.cadence.assignment.enums.SubmissionStatus;
import com.dayo.capstone.cadence.assignment.model.Assignment;
import com.dayo.capstone.cadence.assignment.model.Submission;
import com.dayo.capstone.cadence.assignment.service.SubmissionReviewService;
import com.dayo.capstone.cadence.assignment.service.SubmissionService;
import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionAttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.ResumptionSession;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.repository.ResumptionAttendanceRecordRepository;
import com.dayo.capstone.cadence.attendance.service.AttendanceRecordService;
import com.dayo.capstone.cadence.attendance.service.ResumptionAttendanceRecordService;
import com.dayo.capstone.cadence.attendance.service.ResumptionSessionService;
import com.dayo.capstone.cadence.attendance.service.SessionService;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.service.AuditLogService;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.cohort.repository.FacilitatorCohortRepository;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.common.event.DisputeRaisedEvent;
import com.dayo.capstone.cadence.common.event.DisputeResolvedEvent;
import com.dayo.capstone.cadence.common.event.DomainEvents;
import com.dayo.capstone.cadence.common.exception.ConflictException;
import com.dayo.capstone.cadence.common.exception.ResourceNotFoundException;
import com.dayo.capstone.cadence.dispute.dto.request.RaiseDisputeRequest;
import com.dayo.capstone.cadence.dispute.dto.request.ResolveDisputeRequest;
import com.dayo.capstone.cadence.dispute.dto.response.DisputeResponse;
import com.dayo.capstone.cadence.dispute.enums.DisputeKind;
import com.dayo.capstone.cadence.dispute.enums.DisputeOutcome;
import com.dayo.capstone.cadence.dispute.enums.DisputeStatus;
import com.dayo.capstone.cadence.dispute.model.Dispute;
import com.dayo.capstone.cadence.dispute.repository.DisputeRepository;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.repository.InstitutionRepository;
import com.dayo.capstone.cadence.institution.repository.MembershipRepository;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * B2 disputes (PRD 4.1, 14, 18.2, 18.8). Approved 24 Dec 2026:
 * <ul>
 *   <li>A student may ask about a class's attendance (a missed class too: it
 *       has no record), a daily check-in or a released grade, for
 *       {@code app.disputes.window-days} after the class, day or release.</li>
 *   <li>Facilitators may uphold disputes in their own subjects. Only holders of
 *       MANAGE_DISPUTES for the cohort and the super admin may decline.
 *       Facilitators may instead pass one to an admin, with a note only admins
 *       see.</li>
 *   <li>An answer is final; the student may withdraw while it's unresolved.</li>
 *   <li>Upholding goes through the existing override or regrade, in the same
 *       transaction. A dispute override is marked and left out of A4's
 *       override rate.</li>
 *   <li>Nobody can act on a dispute about themselves.</li>
 * </ul>
 * One unresolved dispute per item: checked here under a lock on the student's
 * membership row (so two concurrent raises queue), and by the partial unique
 * index in 2026-12-27_disputes.sql. Audit rows carry statuses only; the
 * reason and notes never leave the dispute.
 */
@Slf4j
@Service
public class DisputeService {

    private static final Set<DisputeStatus> UNRESOLVED = EnumSet.of(DisputeStatus.OPEN, DisputeStatus.IN_REVIEW);

    private final DisputeRepository disputeRepository;
    private final InstitutionRepository institutionRepository;
    private final MembershipRepository membershipRepository;
    private final UserAdminRoleAssignmentRepository adminGrants;
    private final AdminPermissionService adminPermissionService;
    private final FacilitatorCohortRepository facilitatorCohortRepository;
    private final CohortEnrollmentRepository enrollmentRepository;
    private final SessionService sessionService;
    private final ResumptionSessionService resumptionSessionService;
    private final SubmissionService submissionService;
    private final AttendanceRecordRepository attendanceRecordRepository;
    private final ResumptionAttendanceRecordRepository resumptionRecordRepository;
    private final AttendanceRecordService attendanceRecordService;
    private final ResumptionAttendanceRecordService resumptionRecordService;
    private final SubmissionReviewService submissionReviewService;
    private final AuditLogService auditLogService;
    private final DomainEvents domainEvents;
    private final int windowDays;

    public DisputeService(DisputeRepository disputeRepository, InstitutionRepository institutionRepository,
                          MembershipRepository membershipRepository, UserAdminRoleAssignmentRepository adminGrants,
                          AdminPermissionService adminPermissionService,
                          FacilitatorCohortRepository facilitatorCohortRepository,
                          CohortEnrollmentRepository enrollmentRepository, SessionService sessionService,
                          ResumptionSessionService resumptionSessionService, SubmissionService submissionService,
                          AttendanceRecordRepository attendanceRecordRepository,
                          ResumptionAttendanceRecordRepository resumptionRecordRepository,
                          AttendanceRecordService attendanceRecordService,
                          ResumptionAttendanceRecordService resumptionRecordService,
                          SubmissionReviewService submissionReviewService, AuditLogService auditLogService,
                          DomainEvents domainEvents,
                          @Value("${app.disputes.window-days:14}") int windowDays) {
        this.disputeRepository = disputeRepository;
        this.institutionRepository = institutionRepository;
        this.membershipRepository = membershipRepository;
        this.adminGrants = adminGrants;
        this.adminPermissionService = adminPermissionService;
        this.facilitatorCohortRepository = facilitatorCohortRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.sessionService = sessionService;
        this.resumptionSessionService = resumptionSessionService;
        this.submissionService = submissionService;
        this.attendanceRecordRepository = attendanceRecordRepository;
        this.resumptionRecordRepository = resumptionRecordRepository;
        this.attendanceRecordService = attendanceRecordService;
        this.resumptionRecordService = resumptionRecordService;
        this.submissionReviewService = submissionReviewService;
        this.auditLogService = auditLogService;
        this.domainEvents = domainEvents;
        this.windowDays = windowDays;
    }

    // ── Students ────────────────────────────────────────────────────────────

    @Transactional
    public DisputeResponse raise(User student, Long institutionId, RaiseDisputeRequest request) {
        Institution institution = institution(institutionId);
        Dispute d = new Dispute();
        d.setInstitution(institution);
        d.setKind(request.kind());
        d.setStudent(student);
        d.setRaisedBy(student);
        d.setReason(request.reason().trim());
        LocalDateTime now = LocalDateTime.now();

        switch (request.kind()) {
            case CLASS_ATTENDANCE -> {
                if (request.sessionPublicId() == null) throw new IllegalArgumentException("Say which class this is about");
                Session s = sessionService.findEntityByPublicId(request.sessionPublicId());
                if (!s.getCohort().getInstitution().getId().equals(institutionId)) throw notFound();
                CohortEnrollment e = enrolment(student, s.getCohort());
                if (e.getEnrolledAt() != null && e.getEnrolledAt().isAfter(s.getCreatedAt())) throw notFound();
                if (s.getClosedAt() == null && s.getExpiresAt().isAfter(now)) {
                    throw new IllegalArgumentException("You can ask about a class once it has ended.");
                }
                LocalDateTime ended = s.getClosedAt() != null ? s.getClosedAt() : s.getExpiresAt();
                requireWithinWindow(ended, now, "the class");
                AttendanceStatus current = attendanceRecordRepository.findBySessionAndStudent(s, student)
                        .map(AttendanceRecord::getStatus).orElse(AttendanceStatus.ABSENT);
                requireRequestedStatus(request.requestedStatus(), current);
                d.setRequestedStatus(request.requestedStatus());
                d.setSession(s);
                d.setCohort(s.getCohort());
                d.setSubject(s.getSubject());
                d.setItemKey(DisputeKind.CLASS_ATTENDANCE + ":" + s.getId() + ":" + student.getId());
            }
            case DAILY_CHECK_IN -> {
                if (request.resumptionSessionPublicId() == null) throw new IllegalArgumentException("Say which day this is about");
                ResumptionSession s = resumptionSessionService
                        .findEntityByPublicIdScopedToInstitution(request.resumptionSessionPublicId(), institution);
                CohortEnrollment e = enrolment(student, s.getCohort());
                if (e.getEnrolledAt() != null && e.getEnrolledAt().toLocalDate().isAfter(s.getResumptionDate())) throw notFound();
                if (s.getClosedAt() == null && s.getExpiresAt().isAfter(now)) {
                    throw new IllegalArgumentException("You can ask about a day's check-in once it has closed.");
                }
                LocalDateTime ended = s.getClosedAt() != null ? s.getClosedAt() : s.getExpiresAt();
                requireWithinWindow(ended, now, "the day");
                AttendanceStatus current = resumptionRecordRepository.findByResumptionSessionAndStudent(s, student)
                        .map(ResumptionAttendanceRecord::getEffectiveStatus).orElse(AttendanceStatus.ABSENT);
                requireRequestedStatus(request.requestedStatus(), current);
                d.setRequestedStatus(request.requestedStatus());
                d.setResumptionSession(s);
                d.setCohort(s.getCohort());
                d.setItemKey(DisputeKind.DAILY_CHECK_IN + ":" + s.getId() + ":" + student.getId());
            }
            case GRADE -> {
                if (request.submissionPublicId() == null) throw new IllegalArgumentException("Say which assignment this is about");
                if (request.requestedStatus() != null) throw new IllegalArgumentException("A grade question doesn't take an attendance status");
                Submission sub = submissionService.findEntityByPublicId(request.submissionPublicId());
                Assignment a = sub.getAssignment();
                if (!a.getCohort().getInstitution().getId().equals(institutionId)
                        || !sub.getStudent().getId().equals(student.getId())) throw notFound();
                if (a.getGradesReleasedAt() == null) {
                    throw new IllegalArgumentException("Grades for this assignment haven't been released yet.");
                }
                if (sub.getStatus() != SubmissionStatus.REVIEWED) {
                    throw new IllegalArgumentException("You can ask about a grade once your work has been accepted.");
                }
                requireWithinWindow(a.getGradesReleasedAt(), now, "the grades were released");
                d.setSubmission(sub);
                d.setCohort(a.getCohort());
                d.setSubject(a.getSubject());
                d.setItemKey(DisputeKind.GRADE + ":" + sub.getId() + ":" + student.getId());
            }
        }

        // One unresolved dispute per item. The lock makes a second, concurrent
        // raise for the same student wait here, then see the first one.
        membershipRepository.lockByUserAndInstitution(student, institution)
                .orElseThrow(DisputeService::notFound);
        if (disputeRepository.existsByItemKeyAndStatusIn(d.getItemKey(), UNRESOLVED)) {
            throw new ConflictException("You've already asked about this. You'll be told when it's answered.");
        }
        if (disputeRepository.existsByItemKeyAndStatusIn(d.getItemKey(), EnumSet.of(DisputeStatus.RESOLVED))) {
            throw new ConflictException("This was already answered, and answers are final.");
        }
        Dispute saved = disputeRepository.saveAndFlush(d);
        audit(student, AuditAction.CREATE, saved, null, "{\"kind\":\"" + saved.getKind() + "\",\"status\":\"OPEN\"}");
        domainEvents.publish(new DisputeRaisedEvent(institutionId, student.getId(), reviewersOf(saved),
                saved.getPublicId(), student.getFullName(), saved.getKind().name(), what(saved), itemDate(saved)));
        log.info("Dispute raised: disputePublicId={}, kind={}, institutionId={}", saved.getPublicId(), saved.getKind(), institutionId);
        return toResponse(saved, student);
    }

    @Transactional(readOnly = true)
    public List<DisputeResponse> mine(User student, Long institutionId) {
        return disputeRepository.findMine(student.getId(), institutionId).stream()
                .map(d -> toResponse(d, student)).toList();
    }

    @Transactional
    public DisputeResponse withdraw(User student, Long institutionId, UUID publicId) {
        Dispute d = find(publicId, institutionId);
        if (!d.getStudent().getId().equals(student.getId())) throw notFound();
        if (!d.isUnresolved()) throw new IllegalArgumentException("This has already been " + label(d.getStatus()) + ".");
        String before = statusJson(d);
        d.setStatus(DisputeStatus.WITHDRAWN);
        d.setWithdrawnAt(LocalDateTime.now());
        audit(student, AuditAction.UPDATE, d, before, statusJson(d));
        return toResponse(disputeRepository.save(d), student);
    }

    // ── Reviewers ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<DisputeResponse> list(User viewer, Long institutionId, DisputeStatus status, UUID cohortPublicId, DisputeKind kind) {
        Scope scope = scopeOf(viewer);
        return disputeRepository.findInInstitution(institutionId).stream()
                .filter(d -> !d.getStudent().getId().equals(viewer.getId()))
                .filter(scope::reviews)
                .filter(d -> status == null || d.getStatus() == status)
                .filter(d -> cohortPublicId == null || d.getCohort().getPublicId().equals(cohortPublicId))
                .filter(d -> kind == null || d.getKind() == kind)
                .map(d -> toResponse(d, viewer, scope))
                .toList();
    }

    /** The student's own dispute, or one a reviewer may see. */
    @Transactional(readOnly = true)
    public DisputeResponse get(User viewer, Long institutionId, UUID publicId) {
        Dispute d = find(publicId, institutionId);
        if (d.getStudent().getId().equals(viewer.getId())) return toResponse(d, viewer);
        Scope scope = scopeOf(viewer);
        if (!scope.reviews(d)) throw notFound();
        return toResponse(d, viewer, scope);
    }

    @Transactional
    public DisputeResponse startReview(User viewer, Long institutionId, UUID publicId) {
        Dispute d = reviewable(viewer, institutionId, publicId);
        if (d.getStatus() != DisputeStatus.OPEN) throw new IllegalArgumentException("This dispute is already " + label(d.getStatus()) + ".");
        String before = statusJson(d);
        d.setStatus(DisputeStatus.IN_REVIEW);
        d.setReviewStartedAt(LocalDateTime.now());
        audit(viewer, AuditAction.UPDATE, d, before, statusJson(d));
        return toResponse(disputeRepository.save(d), viewer, scopeOf(viewer));
    }

    /** A facilitator hands it to the admins, with a note only they see. */
    @Transactional
    public DisputeResponse passToAdmin(User viewer, Long institutionId, UUID publicId, String note) {
        Dispute d = reviewable(viewer, institutionId, publicId);
        Scope scope = scopeOf(viewer);
        if (scope.decides(d)) throw new IllegalArgumentException("You can answer this yourself, so there's no one to pass it to.");
        if (!d.isUnresolved()) throw new IllegalArgumentException("This dispute is already " + label(d.getStatus()) + ".");
        if (d.getPassedToAdminAt() != null) throw new IllegalArgumentException("This dispute was already passed to an admin.");
        String before = statusJson(d);
        LocalDateTime now = LocalDateTime.now();
        d.setPassedToAdminAt(now);
        d.setPassedBy(viewer);
        d.setAdminNote(note.trim());
        if (d.getStatus() == DisputeStatus.OPEN) {
            d.setStatus(DisputeStatus.IN_REVIEW);
            d.setReviewStartedAt(now);
        }
        audit(viewer, AuditAction.UPDATE, d, before, "{\"status\":\"" + d.getStatus() + "\",\"passedToAdmin\":true}");
        return toResponse(disputeRepository.save(d), viewer, scope);
    }

    @Transactional
    public DisputeResponse resolve(User viewer, Long institutionId, UUID publicId, ResolveDisputeRequest request) {
        Dispute d = reviewable(viewer, institutionId, publicId);
        Scope scope = scopeOf(viewer);
        if (!d.isUnresolved()) throw new IllegalArgumentException("This dispute is already " + label(d.getStatus()) + ".");
        String note = request.note() == null || request.note().isBlank() ? null : request.note().trim();

        if (request.outcome() == DisputeOutcome.NOT_UPHELD) {
            if (!scope.decides(d)) {
                throw new AccessDeniedException("Only an admin who handles disputes for this cohort, or the super admin, can decline a dispute. You can pass it to an admin.");
            }
            if (note == null) throw new IllegalArgumentException("Say why it isn't upheld. The student will see this note.");
        } else {
            Institution institution = d.getInstitution();
            String reason = "Dispute upheld";
            switch (d.getKind()) {
                case CLASS_ATTENDANCE -> attendanceRecordService.applyOverride(d.getSession(), d.getStudent(),
                        corrected(request, d), reason, viewer, institution, d.getPublicId());
                case DAILY_CHECK_IN -> resumptionRecordService.applyOverride(d.getResumptionSession(), d.getStudent(),
                        corrected(request, d), reason, viewer, institution, d.getPublicId());
                case GRADE -> submissionReviewService.applyRegrade(d.getSubmission(), request.score(), request.passed(),
                        request.feedback(), reason, viewer);
            }
        }
        String before = statusJson(d);
        LocalDateTime now = LocalDateTime.now();
        d.setStatus(DisputeStatus.RESOLVED);
        d.setOutcome(request.outcome());
        d.setResolutionNote(note);
        d.setResolvedBy(viewer);
        d.setResolvedAt(now);
        if (d.getReviewStartedAt() == null) d.setReviewStartedAt(now);
        Dispute saved = disputeRepository.save(d);
        audit(viewer, request.outcome() == DisputeOutcome.UPHELD ? AuditAction.APPROVE : AuditAction.DENY,
                saved, before, "{\"status\":\"RESOLVED\",\"outcome\":\"" + saved.getOutcome() + "\"}");
        domainEvents.publish(new DisputeResolvedEvent(institutionId, viewer.getId(), saved.getStudent().getId(),
                saved.getPublicId(), saved.getKind().name(), what(saved), itemDate(saved)));
        log.info("Dispute resolved: disputePublicId={}, outcome={}", saved.getPublicId(), saved.getOutcome());
        return toResponse(saved, viewer, scope);
    }

    // ── Who may do what ─────────────────────────────────────────────────────

    /**
     * owner: the super admin here. adminCohorts: cohorts the viewer holds
     * MANAGE_DISPUTES for (allCohorts for an institution-wide grant).
     * teaching: "cohortId:subjectId" pairs the viewer teaches.
     */
    private record Scope(Long viewerId, boolean owner, boolean allCohorts, Set<Long> adminCohorts, Set<String> teaching) {
        boolean decides(Dispute d) {
            return owner || allCohorts || adminCohorts.contains(d.getCohort().getId());
        }
        boolean teaches(Dispute d) {
            if (d.getKind() == DisputeKind.DAILY_CHECK_IN || d.getSubject() == null) return false;
            if (teaching.contains(d.getCohort().getId() + ":" + d.getSubject().getId())) return true;
            if (d.getSession() != null && d.getSession().getFacilitator().getId().equals(viewerId)) return true;
            return d.getSubmission() != null && d.getSubmission().getAssignment().getFacilitator().getId().equals(viewerId);
        }
        boolean reviews(Dispute d) {
            return !d.getStudent().getId().equals(viewerId) && (decides(d) || teaches(d));
        }
    }

    private Scope scopeOf(User viewer) {
        boolean owner = viewer.hasRole(Role.SUPER_ADMIN);
        boolean all = false;
        Set<Long> cohorts = new HashSet<>();
        if (!owner && viewer.hasRole(Role.ADMIN)) {
            for (var g : adminPermissionService.activeGrantsInCurrentInstitution(viewer)) {
                if (!g.getAdminRole().getPermissions().contains(Permission.MANAGE_DISPUTES)) continue;
                if (g.getCohort() == null) all = true;
                else cohorts.add(g.getCohort().getId());
            }
        }
        Set<String> teaching = new HashSet<>();
        if (viewer.hasRole(Role.FACILITATOR)) {
            for (var fc : facilitatorCohortRepository.findByFacilitatorAndIsActiveTrue(viewer)) {
                teaching.add(fc.getCohort().getId() + ":" + fc.getSubject().getId());
            }
        }
        return new Scope(viewer.getId(), owner, all, cohorts, teaching);
    }

    private Dispute reviewable(User viewer, Long institutionId, UUID publicId) {
        Dispute d = find(publicId, institutionId);
        if (!scopeOf(viewer).reviews(d)) throw notFound();
        return d;
    }

    // The subject's facilitators (class and grade disputes), MANAGE_DISPUTES
    // holders for the cohort who are active admins here, and the owners.
    private List<Long> reviewersOf(Dispute d) {
        Long institutionId = d.getInstitution().getId();
        Set<Long> admins = new HashSet<>(membershipRepository.findActiveUserIdsWithRole(institutionId, Role.ADMIN));
        Set<Long> recipients = new LinkedHashSet<>(membershipRepository.findActiveUserIdsWithRole(institutionId, Role.SUPER_ADMIN));
        adminGrants.findHoldersForCohorts(institutionId, Permission.MANAGE_DISPUTES, List.of(d.getCohort().getId()))
                .stream().filter(admins::contains).forEach(recipients::add);
        if (d.getKind() != DisputeKind.DAILY_CHECK_IN && d.getSubject() != null) {
            recipients.addAll(facilitatorCohortRepository.findActiveFacilitatorIds(d.getCohort().getId(), d.getSubject().getId()));
        }
        recipients.remove(d.getStudent().getId());
        return List.copyOf(recipients);
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    private CohortEnrollment enrolment(User student, Cohort cohort) {
        return enrollmentRepository.findByStudentAndCohort(student, cohort)
                .filter(CohortEnrollment::isActive)
                .orElseThrow(DisputeService::notFound);
    }

    private void requireWithinWindow(LocalDateTime from, LocalDateTime now, String after) {
        if (now.isAfter(from.plusDays(windowDays))) {
            throw new IllegalArgumentException("You can ask about this for " + windowDays + " days after " + after
                    + ". That time has passed.");
        }
    }

    private static void requireRequestedStatus(AttendanceStatus requested, AttendanceStatus current) {
        if (requested != AttendanceStatus.PRESENT && requested != AttendanceStatus.LATE) {
            throw new IllegalArgumentException("Say what it should say: Present or Late.");
        }
        if (requested == current) throw new IllegalArgumentException("Your attendance already says that.");
    }

    private static AttendanceStatus corrected(ResolveDisputeRequest request, Dispute d) {
        AttendanceStatus s = request.correctedStatus() != null ? request.correctedStatus() : d.getRequestedStatus();
        if (s != AttendanceStatus.PRESENT && s != AttendanceStatus.LATE) {
            throw new IllegalArgumentException("Upholding sets the attendance to Present or Late. To leave it as it is, decline instead.");
        }
        return s;
    }

    private Institution institution(Long institutionId) {
        if (institutionId == null) throw notFound();
        return institutionRepository.findById(institutionId).orElseThrow(DisputeService::notFound);
    }

    private Dispute find(UUID publicId, Long institutionId) {
        return disputeRepository.findInInstitution(publicId, institutionId).orElseThrow(DisputeService::notFound);
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Not found");
    }

    private void audit(User actor, AuditAction action, Dispute d, String before, String after) {
        auditLogService.log(actor.getPublicId(), actor.getRoles().toString(), action, "Dispute", d.getPublicId(), before, after);
    }

    private static String statusJson(Dispute d) {
        return "{\"status\":\"" + d.getStatus() + "\"}";
    }

    private static String label(DisputeStatus s) {
        return switch (s) {
            case OPEN -> "open";
            case IN_REVIEW -> "in review";
            case RESOLVED -> "answered";
            case WITHDRAWN -> "withdrawn";
        };
    }

    static String what(Dispute d) {
        return switch (d.getKind()) {
            case CLASS_ATTENDANCE -> d.getSession().getSubject().getName();
            case DAILY_CHECK_IN -> "the daily check-in";
            case GRADE -> d.getSubmission().getAssignment().getTitle();
        };
    }

    static LocalDate itemDate(Dispute d) {
        return switch (d.getKind()) {
            case CLASS_ATTENDANCE -> d.getSession().getCreatedAt().toLocalDate();
            case DAILY_CHECK_IN -> d.getResumptionSession().getResumptionDate();
            case GRADE -> null;
        };
    }

    private String currentValue(Dispute d) {
        return switch (d.getKind()) {
            case CLASS_ATTENDANCE -> attendanceRecordRepository.findBySessionAndStudent(d.getSession(), d.getStudent())
                    .map(r -> r.getStatus().name()).orElse("ABSENT");
            case DAILY_CHECK_IN -> resumptionRecordRepository.findByResumptionSessionAndStudent(d.getResumptionSession(), d.getStudent())
                    .map(r -> r.getEffectiveStatus().name()).orElse("ABSENT");
            case GRADE -> gradeText(d.getSubmission());
        };
    }

    private static String gradeText(Submission s) {
        Assignment a = s.getAssignment();
        return switch (a.getGradingType()) {
            case MARKS -> s.getScore() == null ? "No mark" : s.getScore().stripTrailingZeros().toPlainString() + " out of "
                    + (a.getMaxMarks() != null ? a.getMaxMarks() : 100);
            case PERCENTAGE -> s.getScore() == null ? "No mark" : s.getScore().stripTrailingZeros().toPlainString() + "%";
            case PASS_FAIL -> s.getPassed() == null ? "Not decided" : (s.getPassed() ? "Pass" : "Fail");
            case FEEDBACK_ONLY -> "Feedback only";
        };
    }

    // The student's view: no admin note, nothing to act on.
    private DisputeResponse toResponse(Dispute d, User student) {
        return base(d).build();
    }

    private DisputeResponse toResponse(Dispute d, User viewer, Scope scope) {
        boolean decides = scope.decides(d);
        boolean open = d.isUnresolved() && !d.getStudent().getId().equals(viewer.getId());
        DisputeResponse.DisputeResponseBuilder b = base(d)
                .canUphold(open && (decides || scope.teaches(d)))
                .canDecline(open && decides)
                .canPass(open && !decides && scope.teaches(d) && d.getPassedToAdminAt() == null);
        if (decides) {
            b.passedToAdminAt(d.getPassedToAdminAt())
                    .passedByName(d.getPassedBy() != null ? d.getPassedBy().getFullName() : null)
                    .adminNote(d.getAdminNote());
        }
        return b.build();
    }

    private DisputeResponse.DisputeResponseBuilder base(Dispute d) {
        UUID item = switch (d.getKind()) {
            case CLASS_ATTENDANCE -> d.getSession().getPublicId();
            case DAILY_CHECK_IN -> d.getResumptionSession().getPublicId();
            case GRADE -> d.getSubmission().getPublicId();
        };
        return DisputeResponse.builder()
                .publicId(d.getPublicId())
                .kind(d.getKind().name())
                .status(d.getStatus().name())
                .outcome(d.getOutcome() != null ? d.getOutcome().name() : null)
                .studentPublicId(d.getStudent().getPublicId())
                .studentName(d.getStudent().getFullName())
                .cohortPublicId(d.getCohort().getPublicId())
                .cohortName(d.getCohort().getName())
                .subjectPublicId(d.getSubject() != null ? d.getSubject().getPublicId() : null)
                .subjectName(d.getSubject() != null ? d.getSubject().getName() : null)
                .itemPublicId(item)
                .itemLabel(d.getKind() == DisputeKind.DAILY_CHECK_IN ? "Daily check-in" : what(d))
                .itemDate(itemDate(d))
                .currentValue(currentValue(d))
                .gradingType(d.getSubmission() != null ? d.getSubmission().getAssignment().getGradingType().name() : null)
                .maxMarks(d.getSubmission() != null ? d.getSubmission().getAssignment().getMaxMarks() : null)
                .requestedStatus(d.getRequestedStatus() != null ? d.getRequestedStatus().name() : null)
                .reason(d.getReason())
                .resolutionNote(d.getResolutionNote())
                .resolvedByName(d.getResolvedBy() != null ? d.getResolvedBy().getFullName() : null)
                .createdAt(d.getCreatedAt())
                .reviewStartedAt(d.getReviewStartedAt())
                .resolvedAt(d.getResolvedAt())
                .withdrawnAt(d.getWithdrawnAt());
    }
}
