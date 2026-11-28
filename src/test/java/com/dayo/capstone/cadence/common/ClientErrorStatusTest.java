package com.dayo.capstone.cadence.common;

import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Malformed requests are the client's error (4xx), never a 500. */
class ClientErrorStatusTest extends IntegrationTestBase {

    private int send(String method, String path, String contentType, String body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", contentType).header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void malformedRequestsGetA4xx() throws Exception {
        Institution inst = institution("Errors School");
        User owner = user("errors");
        member(owner, inst, Role.SUPER_ADMIN);
        String t = login(owner);

        assertThat(send("GET", "/api/users/not-a-uuid", "application/json", null, t)).isEqualTo(400);
        assertThat(send("GET", "/api/no-such-endpoint", "application/json", null, t)).isEqualTo(404);
        assertThat(send("DELETE", "/api/cohorts", "application/json", null, t)).isEqualTo(405);
        assertThat(send("POST", "/api/cohorts", "application/json", "{broken", t)).isEqualTo(400);
        assertThat(send("GET", "/api/admin/analytics?days=abc", "application/json", null, t)).isEqualTo(400);
        assertThat(send("GET", "/api/sessions", "application/json", null, t)).isEqualTo(400);
        assertThat(send("POST", "/api/cohorts", "text/plain", "hello", t)).isEqualTo(415);
    }
}
