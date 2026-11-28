package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wrong passwords are counted and five lock the account for 15 minutes, even
 * against the right password. The count and the audit entries must survive the
 * refused sign-in (they were rolled back with it before).
 */
class LoginLockoutTest extends IntegrationTestBase {

    private Resp login(User u, String password) {
        return call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", password), null);
    }

    @Test
    void fiveWrongPasswordsLockTheAccountEvenAgainstTheRightOne() {
        Institution inst = institution("Lockout School");
        User u = user("lockout");
        member(u, inst, Role.STUDENT);

        for (int i = 1; i <= 4; i++) {
            assertThat(login(u, "Wrong-Password-" + i + "!").status()).isEqualTo(401);
            assertThat(userRepository.findById(u.getId()).orElseThrow().getFailedLoginAttempts()).isEqualTo(i);
        }
        assertThat(login(u, "Wrong-Password-5!").status()).isEqualTo(401);
        assertThat(userRepository.findById(u.getId()).orElseThrow().getLockedUntil()).isNotNull();

        Resp right = login(u, PASSWORD);
        assertThat(right.status()).isEqualTo(401);
        assertThat(right.body().path("message").asText()).contains("locked");

        assertThat(auditLogRepository.findAll()).anySatisfy(a -> {
            assertThat(a.getAction()).isEqualTo(AuditAction.ACCOUNT_LOCKED);
            assertThat(a.getEntityPublicId()).isEqualTo(u.getPublicId().toString());
        });
    }

    @Test
    void aSuccessfulSignInClearsEarlierFailures() {
        Institution inst = institution("Lockout Reset School");
        User u = user("lockreset");
        member(u, inst, Role.STUDENT);

        login(u, "Wrong-Password-1!");
        login(u, "Wrong-Password-2!");
        assertThat(userRepository.findById(u.getId()).orElseThrow().getFailedLoginAttempts()).isEqualTo(2);

        assertThat(login(u, PASSWORD).status()).isEqualTo(200);
        assertThat(userRepository.findById(u.getId()).orElseThrow().getFailedLoginAttempts()).isZero();
    }
}
