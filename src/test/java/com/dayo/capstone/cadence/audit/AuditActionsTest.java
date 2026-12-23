package com.dayo.capstone.cadence.audit;

import com.dayo.capstone.cadence.assignment.model.ExtensionRequest;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.model.AuditLog;
import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.model.Subject;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Item 5: every audit action is recorded or reserved; logout, decisions and platform reads are recorded. */
class AuditActionsTest extends IntegrationTestBase {

    @Autowired JdbcTemplate jdbc;

    private List<AuditLog> rows(AuditAction action, User actor) {
        return auditLogRepository.findAll().stream()
                .filter(a -> a.getAction() == action && actor.getPublicId().toString().equals(a.getActorPublicId()))
                .toList();
    }

    private User platformAdmin() {
        User p = user("platform");
        p.setPlatformAdmin(true);
        return userRepository.save(p);
    }

    @Test
    void everyAuditActionIsRecordedSomewhereOrListedAsReserved() throws IOException {
        String enumSource = Files.readString(Path.of("src/main/java/com/dayo/capstone/cadence/audit/enums/AuditAction.java"));
        String reserved = enumSource.substring(enumSource.indexOf("Reserved:"), enumSource.indexOf("*/"));
        StringBuilder main = new StringBuilder();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".java") && !f.endsWith("AuditAction.java")).toList()) {
                main.append(Files.readString(f));
            }
        }
        for (AuditAction a : AuditAction.values()) {
            boolean recorded = main.toString().matches("(?s).*AuditAction\\." + a.name() + "\\b.*");
            boolean isReserved = reserved.matches("(?s).*\\b" + a.name() + "\\b.*");
            assertThat(recorded || isReserved).as(a + " is neither recorded nor reserved").isTrue();
            assertThat(recorded && isReserved).as(a + " is recorded but still listed as reserved").isFalse();
        }
    }

    @Test
    void signingOutIsRecordedWithNoTokenInTheDetails() {
        Institution inst = institution(unique("Logout Audit"));
        User u = user("logoutAudit");
        member(u, inst, Role.STUDENT);
        Resp in = call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", PASSWORD), null);
        String access = in.text("accessToken");
        String refresh = in.text("refreshToken");
        assertThat(call("POST", "/api/auth/logout", refresh, access).status()).isEqualTo(204);

        assertThat(rows(AuditAction.LOGOUT, u)).singleElement().satisfies(a -> {
            assertThat(a.getEntityPublicId()).isEqualTo(u.getPublicId().toString());
            assertThat(a.getActorRole()).isEqualTo("[STUDENT]");
            assertThat(a.getBeforeState()).isNull();
            assertThat(a.getAfterState()).isNull();
        });
        // A second logout with the same, now dead, tokens writes no new row.
        assertThat(call("POST", "/api/auth/logout", refresh, access).status()).isEqualTo(204);
        assertThat(rows(AuditAction.LOGOUT, u)).hasSize(1);
        // A valid access token with a refresh token that names no session records nothing.
        Resp again = call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", PASSWORD), null);
        assertThat(call("POST", "/api/auth/logout", "\"not-a-refresh-token\"", again.text("accessToken")).status()).isEqualTo(204);
        assertThat(rows(AuditAction.LOGOUT, u)).hasSize(1);
        // Signing out of that second session with its own refresh token is recorded.
        assertThat(call("POST", "/api/auth/logout", again.text("refreshToken"), again.text("accessToken")).status()).isEqualTo(204);
        assertThat(rows(AuditAction.LOGOUT, u)).hasSize(2);
        // Logging out with tokens that name no one (forged) records nothing.
        long before = auditLogRepository.count();
        assertThat(call("POST", "/api/auth/logout", "\"not-a-refresh-token\"", "not.a.jwt").status()).isEqualTo(204);
        assertThat(auditLogRepository.count()).isEqualTo(before);
    }

    @Test
    void extensionDecisionsAreRecordedAsApproveAndDenyWithoutTheReasons() {
        Institution inst = institution(unique("Extension Audit"));
        Cohort c = cohort(inst);
        Subject s = subject(inst);
        User fac = user("extFac");
        member(fac, inst, Role.FACILITATOR);
        User st1 = user("extSt1");
        member(st1, inst, Role.STUDENT);
        User st2 = user("extSt2");
        member(st2, inst, Role.STUDENT);
        ExtensionRequest yes = extensionRequest(c, s, fac, st1);
        ExtensionRequest no = extensionRequest(c, s, fac, st2);
        String t = tokenIn(fac, inst);

        assertThat(call("PATCH", "/api/extension-requests/" + yes.getPublicId() + "/review",
                Map.of("approve", true, "reviewNote", "Private note about health"), t).status()).isEqualTo(200);
        assertThat(call("PATCH", "/api/extension-requests/" + no.getPublicId() + "/review",
                Map.of("approve", false, "reviewNote", "Private note"), t).status()).isEqualTo(200);

        assertThat(rows(AuditAction.APPROVE, fac)).singleElement().satisfies(a -> {
            assertThat(a.getEntityType()).isEqualTo("ExtensionRequest");
            assertThat(a.getEntityPublicId()).isEqualTo(yes.getPublicId().toString());
            assertThat(a.getAfterState()).contains("\"status\":\"APPROVED\"", "\"newDeadline\"").doesNotContain("Private");
        });
        assertThat(rows(AuditAction.DENY, fac)).singleElement().satisfies(a -> {
            assertThat(a.getEntityPublicId()).isEqualTo(no.getPublicId().toString());
            assertThat(a.getAfterState()).isEqualTo("{\"status\":\"DENIED\"}");
        });
        // A repeat review is refused and records nothing.
        assertThat(call("PATCH", "/api/extension-requests/" + no.getPublicId() + "/review",
                Map.of("approve", true), t).status()).isEqualTo(400);
        assertThat(rows(AuditAction.APPROVE, fac)).hasSize(1);
    }

    @Test
    void theInstitutionListRecordsPlatformAccessOncePerInstitutionPerWindow() {
        Institution a = institution(unique("Access A"));
        Institution b = institution(unique("Access B"));
        User platform = platformAdmin();
        String pt = login(platform);

        assertThat(get("/api/platform/overview", pt).status()).isEqualTo(200);
        assertThat(rows(AuditAction.PLATFORM_ACCESS, platform)).as("counts only: not recorded").isEmpty();

        assertThat(get("/api/platform/institutions", pt).status()).isEqualTo(200);
        List<AuditLog> first = rows(AuditAction.PLATFORM_ACCESS, platform);
        assertThat(first).extracting(AuditLog::getEntityPublicId)
                .contains(a.getPublicId().toString(), b.getPublicId().toString())
                .doesNotHaveDuplicates();
        assertThat(first).allSatisfy(r -> {
            assertThat(r.getEntityType()).isEqualTo("Institution");
            assertThat(r.getActorRole()).isEqualTo("[PLATFORM_ADMIN]");
            assertThat(r.getAfterState()).isEqualTo("{\"view\":\"institutions\"}");
        });

        // Again within the window: nothing new.
        get("/api/platform/institutions", pt);
        assertThat(rows(AuditAction.PLATFORM_ACCESS, platform)).hasSameSizeAs(first);

        // Once the window has passed for institution A only, A is recorded again.
        jdbc.update("UPDATE audit_log SET created_at = created_at - INTERVAL '1' HOUR WHERE actor_public_id = ? "
                + "AND action = 'PLATFORM_ACCESS' AND entity_public_id = ?", platform.getPublicId().toString(), a.getPublicId().toString());
        get("/api/platform/institutions", pt);
        assertThat(rows(AuditAction.PLATFORM_ACCESS, platform)).hasSize(first.size() + 1)
                .filteredOn(r -> r.getEntityPublicId().equals(a.getPublicId().toString())).hasSize(2);

        // Another platform admin gets their own record.
        User other = platformAdmin();
        get("/api/platform/institutions", login(other));
        assertThat(rows(AuditAction.PLATFORM_ACCESS, other)).extracting(AuditLog::getEntityPublicId)
                .contains(a.getPublicId().toString(), b.getPublicId().toString());
    }

    @Test
    void onlyPlatformAdminsReachTheConsoleAndOthersLeaveNoAccessRecord() {
        Institution inst = institution(unique("Not Platform"));
        User owner = user("notPlatformOwner");
        member(owner, inst, Role.SUPER_ADMIN);
        assertThat(get("/api/platform/institutions", tokenIn(owner, inst)).status()).isEqualTo(403);
        assertThat(rows(AuditAction.PLATFORM_ACCESS, owner)).isEmpty();
    }
}
