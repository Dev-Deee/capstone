package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.cohort.model.Cohort;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.institution.service.SuperAdminSeeder;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Item 9: application log lines carry public ids, never email addresses, phone
 * numbers, invite codes or free-text reasons. The log email provider's own
 * line (local development only; prod refuses it) is checked separately.
 */
@ExtendWith(OutputCaptureExtension.class)
class PersonalDataLoggingTest extends IntegrationTestBase {

    @Autowired SuperAdminSeeder seeder;
    @Value("${app.seed.super-admin.email}") String seededEmail;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    // Every application log line (each starts with a timestamp), except the log
    // email provider's: that one prints the whole message, over several lines,
    // for local development, and the prod profile refuses that provider.
    private static List<String> appLines(CapturedOutput output) {
        return Arrays.stream(output.getAll().split("\n"))
                .filter(l -> l.matches("^\\d{4}-\\d{2}-\\d{2}T.*"))
                .filter(l -> !l.contains("(log provider — not sent)"))
                .toList();
    }

    @Test
    void aFailedSignInLogsTheAccountIdNotWhatWasTyped(CapturedOutput output) {
        Institution inst = institution(unique("Login Log"));
        User u = user("loginLog");
        member(u, inst, Role.STUDENT);
        assertThat(call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", "wrong-password-1"), null)
                .status()).isEqualTo(401);
        assertThat(call("POST", "/api/auth/login", Map.of("identifier", u.getPhoneNumber(), "password", "wrong-password-1"), null)
                .status()).isEqualTo(401);

        assertThat(appLines(output)).noneMatch(l -> l.contains(u.getEmail()) || l.contains(u.getPhoneNumber()))
                .anyMatch(l -> l.contains("Failed login attempt: userPublicId=" + u.getPublicId()));
    }

    @Test
    void anAdminEmailChangeLogsNeitherAddressNorTheReason(CapturedOutput output) {
        Institution inst = institution(unique("Email Log"));
        User owner = user("emailLogOwner");
        member(owner, inst, Role.SUPER_ADMIN);
        User u = user("emailLogTarget");
        member(u, inst, Role.STUDENT);
        String oldEmail = u.getEmail();
        String newEmail = "renamed-" + oldEmail;
        assertThat(call("PATCH", "/api/auth/" + u.getPublicId() + "/email",
                Map.of("newEmail", newEmail, "reason", "Typo spotted by Mrs Adeyemi"), tokenIn(owner, inst)).status())
                .isIn(200, 204);

        assertThat(appLines(output))
                .noneMatch(l -> l.contains(oldEmail) || l.contains(newEmail) || l.contains("Adeyemi"))
                .anyMatch(l -> l.contains("Admin changed email: userPublicId=" + u.getPublicId()));
    }

    @Test
    void inviteCodesAndTheirRecipientsStayOutOfTheLog(CapturedOutput output) {
        Institution inst = institution(unique("Code Log"));
        Cohort c = cohort(inst);
        User owner = user("codeLogOwner");
        member(owner, inst, Role.SUPER_ADMIN);
        String t = tokenIn(owner, inst);
        Resp created = call("POST", "/api/cohorts/invite-codes", Map.of("cohortPublicId", c.getPublicId().toString()), t);
        String code = created.text("code");
        String to = "invitee-" + unique("x").replace(" ", "") + "@example.test";
        assertThat(call("POST", "/api/cohorts/invite-codes/" + created.text("publicId") + "/send",
                Map.of("emails", List.of(to)), t).status()).isEqualTo(200);

        // Wait for the async email so its "Email sent" line is captured too.
        long deadline = System.currentTimeMillis() + 5000;
        while (!output.getAll().contains("Email sent:") && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        assertThat(appLines(output)).noneMatch(l -> l.contains(code) || l.contains(to))
                .anyMatch(l -> l.contains("Invite code shared: cohortPublicId=" + c.getPublicId()))
                .anyMatch(l -> l.contains("Email sent: provider=log"));
    }

    @Test
    void theSeederLogsTheAccountIdNotItsEmail(CapturedOutput output) throws Exception {
        User seeded = userRepository.findByEmail(seededEmail).orElseThrow();
        // Undo the startup seeding's membership so this run has something to log.
        jdbc.update("DELETE FROM membership_roles WHERE membership_id IN (SELECT id FROM membership WHERE user_id = ?)", seeded.getId());
        jdbc.update("DELETE FROM membership WHERE user_id = ?", seeded.getId());
        seeder.run(new DefaultApplicationArguments());
        assertThat(output.getAll()).doesNotContain(seededEmail)
                .contains("granted SUPER_ADMIN of", "userPublicId=" + seeded.getPublicId());
    }
}
