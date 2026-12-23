package com.dayo.capstone.cadence.user;

import com.dayo.capstone.cadence.attendance.enums.AttendanceStatus;
import com.dayo.capstone.cadence.attendance.enums.VerificationMethod;
import com.dayo.capstone.cadence.attendance.model.AttendanceRecord;
import com.dayo.capstone.cadence.attendance.model.Session;
import com.dayo.capstone.cadence.attendance.repository.AttendanceRecordRepository;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.cohort.model.CohortEnrollment;
import com.dayo.capstone.cadence.cohort.repository.CohortEnrollmentRepository;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.notification.model.PushSubscription;
import com.dayo.capstone.cadence.notification.repository.PushSubscriptionRepository;
import com.dayo.capstone.cadence.security.model.WebAuthnCredential;
import com.dayo.capstone.cadence.security.repository.WebAuthnCredentialRepository;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Deleting your own account: password again, sole-owner block, anonymised, every session ended, records kept. */
class AccountDeletionTest extends IntegrationTestBase {

    @Autowired CohortEnrollmentRepository enrollments;
    @Autowired AttendanceRecordRepository records;
    @Autowired PushSubscriptionRepository pushSubscriptions;
    @Autowired WebAuthnCredentialRepository credentials;
    @Autowired JdbcTemplate jdbc;

    Institution inst;
    Cohort cohort;
    User owner, student;
    Session session;

    @BeforeEach
    void setUp() {
        inst = institution(unique("Leaving College"));
        cohort = cohort(inst);
        owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        User fac = user("fac");
        member(fac, inst, Role.FACILITATOR);
        student = user("leaver");
        member(student, inst, Role.STUDENT);
        student.setMiddleName("Middle");
        student.setInstitutionStudentId("STU-" + UUID.randomUUID());
        student.setProfileImageUrl("https://images.example.test/" + UUID.randomUUID() + ".png");
        student.setPhoneVerified(true);
        student.setWebAuthnCapable(true);
        student = userRepository.save(student);
        CohortEnrollment e = new CohortEnrollment();
        e.setStudent(student);
        e.setCohort(cohort);
        e.setEnrolledAt(LocalDateTime.now().minusDays(10));
        enrollments.save(e);
        session = session(cohort, subject(inst), fac);
        AttendanceRecord r = new AttendanceRecord();
        r.setSession(session);
        r.setStudent(student);
        r.setStatus(AttendanceStatus.PRESENT);
        r.setVerificationMethod(VerificationMethod.CODE);
        r.setSubmittedAt(LocalDateTime.now());
        records.save(r);

        PushSubscription p = new PushSubscription();
        p.setUser(student);
        p.setEndpoint("https://push.example.test/" + UUID.randomUUID());
        p.setP256dh("key");
        p.setAuth("auth");
        pushSubscriptions.save(p);
        WebAuthnCredential c = new WebAuthnCredential();
        c.setUser(student);
        c.setCredentialId(UUID.randomUUID().toString());
        c.setPublicKeyCose("cose");
        c.setDeviceLabel("Phone");
        credentials.save(c);
    }

    private int count(String table, String column) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, student.getId());
    }

    @Test
    void theWrongPasswordOrNoPasswordChangesNothing() {
        String token = login(student);
        Resp wrong = call("DELETE", "/api/users/me", Map.of("password", PASSWORD + "-nope"), token);
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.message()).isEqualTo("That password isn't right");
        assertThat(call("DELETE", "/api/users/me", Map.of(), token).status()).isEqualTo(400);
        assertThat(call("DELETE", "/api/users/me", null, token).status()).isEqualTo(400);

        User unchanged = userRepository.findById(student.getId()).orElseThrow();
        assertThat(unchanged.isDeleted()).isFalse();
        assertThat(unchanged.getFirstName()).isEqualTo("leaver");
        assertThat(get("/api/users/me", token).status()).isEqualTo(200);
    }

    @Test
    void deletingAnonymisesRemovesDevicesAndEndsEverySessionButKeepsRecords() {
        String email = student.getEmail();
        String other = login(student);                 // a second device
        String token = login(student);
        assertThat(call("POST", "/api/auth/forgot-password", Map.of("email", email), null).status()).isLessThan(300);
        jdbc.update("INSERT INTO notification (public_id, created_at, recipient_id, institution_id, type, title, body, "
                        + "channel, dedupe_key) VALUES (?, ?, ?, ?, 'COHORT_CHANGED', 't', 'b', 'IN_APP', ?)",
                UUID.randomUUID(), LocalDateTime.now(), student.getId(), inst.getId(), UUID.randomUUID().toString());
        assertThat(count("refresh_token", "user_id")).isGreaterThanOrEqualTo(2);
        assertThat(count("password_reset_token", "user_id")).isEqualTo(1);
        assertThat(count("notification", "recipient_id")).isEqualTo(1);

        Resp deleted = call("DELETE", "/api/users/me", Map.of("password", PASSWORD), token);
        assertThat(deleted.status()).isEqualTo(204);

        User after = userRepository.findById(student.getId()).orElseThrow();
        assertThat(after.isDeleted()).isTrue();
        assertThat(after.getFullName()).isEqualTo("Deleted User");
        assertThat(after.getMiddleName()).isNull();
        assertThat(after.getEmail()).isEqualTo("deleted-" + student.getId() + "@anonymized.local");
        assertThat(after.getPhoneNumber()).isNull();
        assertThat(after.isPhoneVerified()).isFalse();
        assertThat(after.getInstitutionStudentId()).isNull();
        assertThat(after.getProfileImageUrl()).isNull();
        assertThat(after.isWebAuthnCapable()).isFalse();
        assertThat(after.getPasswordHash()).isNull();

        // Devices, push, biometrics, pending codes and their own notifications are gone.
        assertThat(count("refresh_token", "user_id")).isZero();
        assertThat(count("push_subscription", "user_id")).isZero();
        assertThat(count("webauthn_credential", "user_id")).isZero();
        assertThat(count("password_reset_token", "user_id")).isZero();
        assertThat(count("notification", "recipient_id")).isZero();

        // Records stay, attached to the anonymised account.
        assertThat(count("attendance_record", "student_id")).isEqualTo(1);
        assertThat(enrollments.findByStudentAndCohort(after, cohort).orElseThrow().isActive()).isTrue();

        // Every session has ended, and the old email no longer signs in.
        assertThat(get("/api/users/me", token).status()).isIn(401, 403);
        assertThat(get("/api/users/me", other).status()).isIn(401, 403);
        assertThat(call("POST", "/api/auth/login", Map.of("identifier", email, "password", PASSWORD), null).status())
                .isEqualTo(401);

        // Audited, with nothing personal in the row.
        Map<String, Object> audit = jdbc.queryForMap("SELECT actor_public_id, before_state, after_state FROM audit_log "
                + "WHERE action = 'DELETE' AND entity_type = 'User' AND entity_public_id = ?", student.getPublicId().toString());
        assertThat(audit.get("actor_public_id")).isEqualTo(student.getPublicId().toString());
        assertThat(audit.get("before_state")).isNull();
        assertThat(audit.get("after_state")).isNull();
    }

    @Test
    void anOwnerWithAnotherOwnerBesideThemCanDelete() {
        User second = user("second");
        member(second, inst, Role.SUPER_ADMIN);
        assertThat(call("DELETE", "/api/users/me", Map.of("password", PASSWORD), login(owner)).status()).isEqualTo(204);
        assertThat(userRepository.findById(owner.getId()).orElseThrow().isDeleted()).isTrue();
    }
}
