package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signing out revokes the refresh token and the access token. The web app
 * sends the refresh token as a JSON string; before, the quotes stopped it from
 * matching, so the refresh token kept working after sign-out.
 */
class LogoutTest extends IntegrationTestBase {

    @Test
    void signingOutRevokesBothTokens() {
        Institution inst = institution("Logout School");
        User u = user("logout");
        member(u, inst, Role.STUDENT);
        Resp in = call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", PASSWORD), null);
        String access = in.text("accessToken");
        String refresh = in.text("refreshToken");

        // Exactly what the web app sends: JSON.stringify(refreshToken).
        assertThat(call("POST", "/api/auth/logout", refresh, access).status()).isEqualTo(204);

        assertThat(call("POST", "/api/auth/refresh", Map.of("refreshToken", refresh), null).status())
                .isGreaterThanOrEqualTo(400);
        assertThat(get("/api/users/me", access).status()).isIn(401, 403);
    }
}
