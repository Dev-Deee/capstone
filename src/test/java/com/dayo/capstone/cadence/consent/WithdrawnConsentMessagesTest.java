package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.common.event.DomainEvents;
import com.dayo.capstone.cadence.common.event.StudentCohortChangedEvent;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.security.service.EmailService;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Someone who withdrew consent gets no notifications, push, nudges, messaging
 * or announcement alerts, notification email or invitations. They stay on
 * rosters and their records are kept. Someone who simply hasn't agreed yet
 * still gets messages.
 */
class WithdrawnConsentMessagesTest extends IntegrationTestBase {

    @MockitoSpyBean EmailService emailService;
    @Autowired DomainEvents domainEvents;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository enrollmentRepository;

    Institution inst;
    Cohort cohort;
    User owner, fac, withdrawn, notYet, agreed;

    @BeforeEach
    void setUp() {
        inst = institution(unique("Quiet College"));
        cohort = cohort(inst);
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        fac = user("fac");
        member(fac, inst, Role.FACILITATOR);
        withdrawn = enrolled("withdrawn");
        withdrawn.setConsentGiven(false);
        withdrawn.setConsentWithdrawnAt(LocalDateTime.now().minusHours(1));
        withdrawn = userRepository.save(withdrawn);
        notYet = enrolled("notYet");
        notYet.setConsentGiven(false);
        notYet.setConsentVersion(null);
        notYet = userRepository.save(notYet);
        agreed = enrolled("agreed");
    }

    private User enrolled(String label) {
        User s = user(label);
        member(s, inst, Role.STUDENT);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(s);
        e.setCohort(cohort);
        e.setEnrolledAt(LocalDateTime.now().minusDays(1));
        enrollmentRepository.save(e);
        return s;
    }

    private int notificationsOf(User u) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE recipient_id = ?", Integer.class, u.getId());
    }

    private void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("timed out");
            Thread.sleep(50);
        }
        Thread.sleep(300); // anything else in flight would have landed by now
    }

    @Test
    void aWithdrawnPersonGetsNoNotificationOrNotificationEmailButSomeoneNotYetAskedDoes() throws Exception {
        Session session = session(cohort, subject(inst), fac);
        String token = tokenIn(fac, inst);
        for (User s : List.of(withdrawn, notYet, agreed)) {
            Resp r = call("PUT", "/api/sessions/" + session.getPublicId() + "/attendance/" + s.getPublicId(),
                    Map.of("status", "LATE", "reason", "Arrived after the code changed"), token);
            assertThat(r.status()).isEqualTo(200);
        }
        await(() -> notificationsOf(agreed) == 1 && notificationsOf(notYet) == 1);
        assertThat(notificationsOf(withdrawn)).isZero();
        // ATTENDANCE_OVERRIDDEN is emailed by default: not to the withdrawn student.
        verify(emailService, timeout(2000)).sendNotification(eq(agreed.getEmail()), anyString(), anyString());
        verify(emailService, timeout(2000)).sendNotification(eq(notYet.getEmail()), anyString(), anyString());
        verify(emailService, never()).sendNotification(eq(withdrawn.getEmail()), anyString(), anyString());
        // Their record is kept, and they stay on the roster.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM attendance_record WHERE student_id = ?", Integer.class,
                withdrawn.getId())).isEqualTo(1);
        assertThat(enrollmentRepository.findByStudentAndCohort(withdrawn, cohort).orElseThrow().isActive()).isTrue();
    }

    @Test
    void everyEventGoesThroughTheSameFilterAndGivingConsentAgainEndsIt() throws Exception {
        tx.executeWithoutResult(s -> domainEvents.publish(new StudentCohortChangedEvent(inst.getId(), null,
                withdrawn.getId(), null, "Somewhere", UUID.randomUUID())));
        tx.executeWithoutResult(s -> domainEvents.publish(new StudentCohortChangedEvent(inst.getId(), null,
                agreed.getId(), null, "Somewhere", UUID.randomUUID())));
        await(() -> notificationsOf(agreed) == 1);
        assertThat(notificationsOf(withdrawn)).isZero();

        // Agrees again: messages resume.
        String token = login(withdrawn); // a withdrawn session can only sign in and give consent
        Resp consent = call("POST", "/api/consent", Map.of("type", "GENERAL", "version", "v1"), token);
        assertThat(consent.status()).isEqualTo(200);
        tx.executeWithoutResult(s -> domainEvents.publish(new StudentCohortChangedEvent(inst.getId(), null,
                withdrawn.getId(), null, "Somewhere else", UUID.randomUUID())));
        await(() -> notificationsOf(withdrawn) == 1);
    }

    @Test
    void aStaffInviteToSomeoneWhoWithdrewIsRefusedAndSendsNothing() {
        Institution other = institution(unique("Hiring College"));
        User otherOwner = user("otherOwner");
        member(otherOwner, other, Role.SUPER_ADMIN);
        String token = tokenIn(otherOwner, other);

        Resp refused = call("POST", "/api/auth/staff-invites", invite(withdrawn.getEmail()), token);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.message()).isEqualTo("This person can't receive invitations from Cadence right now.");
        verify(emailService, never()).send(eq(withdrawn.getEmail()), anyString(), anyString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM staff_invite_token WHERE LOWER(email) = LOWER(?)",
                Integer.class, withdrawn.getEmail())).isZero();

        // Not yet asked isn't withdrawn: they can be invited.
        assertThat(call("POST", "/api/auth/staff-invites", invite(notYet.getEmail()), token).status()).isEqualTo(201);
        verify(emailService, timeout(2000)).send(eq(notYet.getEmail()), anyString(), anyString());
    }

    private Map<String, Object> invite(String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("email", email);
        m.put("targetRole", Role.FACILITATOR.name());
        return m;
    }

    @Test
    void inviteCodeEmailsSkipSomeoneWhoWithdrewAndSayHowManyWereSkipped() {
        String token = tokenIn(owner, inst);
        Resp created = call("POST", "/api/cohorts/invite-codes", Map.of("cohortPublicId", cohort.getPublicId().toString()), token);
        String stranger = "newcomer-" + UUID.randomUUID() + "@example.test";
        Resp sent = call("POST", "/api/cohorts/invite-codes/" + created.text("publicId") + "/send",
                Map.of("emails", List.of(withdrawn.getEmail(), stranger, notYet.getEmail())), token);
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.body().get("emailsSent").asInt()).isEqualTo(2);
        assertThat(sent.body().get("skipped").asInt()).isEqualTo(1);
        verify(emailService, timeout(2000)).send(eq(stranger), anyString(), anyString());
        verify(emailService, timeout(2000)).send(eq(notYet.getEmail()), anyString(), anyString());
        verify(emailService, never()).send(eq(withdrawn.getEmail()), anyString(), anyString());
    }

    @Test
    void passwordResetStillReachesSomeoneWhoWithdrew() {
        // Essential: they may need it to agree again or to delete their account.
        assertThat(call("POST", "/api/auth/forgot-password", Map.of("email", withdrawn.getEmail()), null).status())
                .isLessThan(300);
        verify(emailService, timeout(2000)).send(eq(withdrawn.getEmail()), eq("Reset your Cadence password"), anyString());
    }
}
