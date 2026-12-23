package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The privacy notice moved to v2; people who agreed to v1 are asked again. */
@TestPropertySource(properties = "app.consent.current-version=v2")
class ConsentVersionRaisedTest extends ConsentTestSupport {

    @Test
    void someoneWhoAgreedToTheOldVersionIsAskedAgainAtSignIn() {
        Institution inst = institution(unique("Raised"));
        User u = user("old");
        member(u, inst, Role.STUDENT);
        u.setConsentVersion("v1");
        userRepository.save(u);

        Resp in = call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", PASSWORD), null);
        assertThat(in.body().get("consentRequired").asBoolean()).isTrue();
        String t = in.text("accessToken");
        Resp blocked = get("/api/auth/devices", t);
        assertThat(blocked.status()).isEqualTo(403);
        assertThat(blocked.text("code")).isEqualTo("CONSENT_REQUIRED");

        assertThat(get("/api/consent/version", null).text("currentVersion")).isEqualTo("v2");
        // Agreeing to the version the page showed before the change isn't enough.
        assertThat(call("POST", "/api/consent", Map.of("type", "GENERAL", "version", "v1"), t).status()).isEqualTo(409);
        assertThat(call("POST", "/api/consent", Map.of("type", "GENERAL", "version", "v2"), t).status()).isEqualTo(200);
        assertThat(get("/api/auth/devices", t).status()).isEqualTo(200);
        assertThat(reload(u).getConsentVersion()).isEqualTo("v2");
        assertThat(consentRows(u.getPublicId())).singleElement().satisfies(a -> {
            assertThat(a.getAction()).isEqualTo(AuditAction.CONSENT_GIVEN);
            assertThat(a.getAfterState()).isEqualTo("{\"type\":\"GENERAL\",\"version\":\"v2\"}");
        });
    }

    @Test
    void someoneOnTheCurrentVersionIsNotAsked() {
        Institution inst = institution(unique("Raised"));
        User u = user("current");
        member(u, inst, Role.STUDENT);
        assertThat(get("/api/auth/devices", login(u)).status()).isEqualTo(200);
    }
}
