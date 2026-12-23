package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class ConsentTest extends ConsentTestSupport {

    private static final Map<String, String> GENERAL = Map.of("type", "GENERAL");
    private static final Map<String, String> GPS = Map.of("type", "GPS");

    private static Map<String, String> give(String type, String version) {
        return Map.of("type", type, "version", version);
    }

    private Resp signIn(User u, String device) {
        Resp r = call("POST", "/api/auth/login", Map.of("identifier", u.getEmail(), "password", PASSWORD), null, device);
        assertThat(r.status()).isEqualTo(200);
        return r;
    }

    private static void assertConsentRequired(Resp r) {
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.text("code")).isEqualTo("CONSENT_REQUIRED");
    }

    // ── Invite acceptance ─────────────────────────────────────────────────

    @Test
    void acceptingAnInviteAsANewAccountRequiresConsentAndRecordsIt() {
        Institution inst = institution(unique("Consent"));
        User owner = user("owner");
        member(owner, inst, Role.SUPER_ADMIN);
        String email = unique("invitee") + "@test.cadence";
        String raw = rawInvite(inst, owner, email, Role.FACILITATOR);

        assertThat(call("POST", "/api/auth/accept-invite", Map.of("token", raw, "password", PASSWORD), null).status())
                .isEqualTo(400);
        assertThat(call("POST", "/api/auth/accept-invite",
                Map.of("token", raw, "password", PASSWORD, "consentGiven", false), null).status()).isEqualTo(400);
        // A page left open across a notice change can't record agreement to old text.
        assertThat(call("POST", "/api/auth/accept-invite",
                Map.of("token", raw, "password", PASSWORD, "consentGiven", true, "consentVersion", "v0"), null).status())
                .isEqualTo(409);
        assertThat(userRepository.findByEmailIgnoreCase(email)).isEmpty();

        String version = get("/api/consent/version", null).text("currentVersion");
        assertThat(version).isEqualTo("v1");
        Resp ok = call("POST", "/api/auth/accept-invite",
                Map.of("token", raw, "password", PASSWORD, "consentGiven", true, "consentVersion", version), null);
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.body().get("consentRequired").asBoolean()).isFalse();

        User created = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(created.isConsentGiven()).isTrue();
        assertThat(created.getConsentVersion()).isEqualTo("v1");
        // One row, holding the consent type and version only.
        assertThat(consentRows(created.getPublicId())).singleElement().satisfies(a -> {
            assertThat(a.getAction()).isEqualTo(AuditAction.CONSENT_GIVEN);
            assertThat(a.getAfterState()).isEqualTo("{\"type\":\"GENERAL\",\"version\":\"v1\"}");
            assertThat(a.getBeforeState()).isNull();
        });
    }

    @Test
    void institutionSignUpRecordsTheCurrentVersionAndAuditsIt() {
        String email = unique("founder") + "@test.cadence";
        Map<String, Object> m = new HashMap<>();
        m.put("institutionName", "Consent Academy");
        m.put("handle", unique("consent").toLowerCase().replaceAll("[^a-z0-9]", ""));
        m.put("firstName", "Ada");
        m.put("lastName", "Founder");
        m.put("email", email);
        m.put("phoneNumber", "+234" + String.format("%010d", System.nanoTime() % 10_000_000_000L));
        m.put("password", PASSWORD);
        m.put("consentGiven", true);
        assertThat(call("POST", "/api/institutions/signup", m, null).status()).isEqualTo(201);
        User founder = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(founder.getConsentVersion()).isEqualTo("v1");
        assertThat(count(founder.getPublicId(), AuditAction.CONSENT_GIVEN, "GENERAL")).isEqualTo(1);
    }

    // ── Withdrawal ────────────────────────────────────────────────────────

    @Test
    void withdrawingSignsOutEveryDeviceAndLeavesOnlyConsentOrDeletion() {
        Institution inst = institution(unique("Consent"));
        User u = user("withdraw");
        member(u, inst, Role.STUDENT);
        Resp phone = signIn(u, "phone");
        Resp laptop = signIn(u, "laptop");
        assertThat(get("/api/auth/devices", laptop.text("accessToken")).status()).isEqualTo(200);

        Resp withdrawn = call("POST", "/api/consent/withdraw", GENERAL, phone.text("accessToken"));
        assertThat(withdrawn.status()).isEqualTo(200);
        assertThat(withdrawn.body().get("consentRequired").asBoolean()).isTrue();

        // This device: signed out at once.
        assertThat(get("/api/users/me", phone.text("accessToken")).status()).isIn(401, 403);
        // The other device: can't refresh, and its live access token is limited right away.
        assertThat(call("POST", "/api/auth/refresh", Map.of("refreshToken", laptop.text("refreshToken")), null).status())
                .isNotEqualTo(200);
        assertConsentRequired(get("/api/auth/devices", laptop.text("accessToken")));

        // Signing in again works, but only reaches the consent screen, the profile and deletion.
        Resp again = signIn(u, "phone");
        assertThat(again.body().get("consentRequired").asBoolean()).isTrue();
        String t = again.text("accessToken");
        assertConsentRequired(get("/api/auth/devices", t));
        assertConsentRequired(call("POST", "/api/auth/switch-institution",
                Map.of("institutionPublicId", inst.getPublicId().toString()), t));
        Resp me = get("/api/users/me", t);
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body().get("consentRequired").asBoolean()).isTrue();
        assertThat(get("/api/consent", t).body().get("consentWithdrawnAt").isNull()).isFalse();

        // Giving consent again restores access on the same session.
        assertThat(call("POST", "/api/consent", give("GENERAL", "v1"), t).status()).isEqualTo(200);
        assertThat(get("/api/auth/devices", t).status()).isEqualTo(200);
        assertThat(reload(u).getConsentWithdrawnAt()).isNull();

        assertThat(count(u.getPublicId(), AuditAction.CONSENT_WITHDRAWN, "GENERAL")).isEqualTo(1);
        assertThat(count(u.getPublicId(), AuditAction.CONSENT_GIVEN, "GENERAL")).isEqualTo(1);
        assertThat(consentRows(u.getPublicId())).allSatisfy(a ->
                assertThat(a.getAfterState()).matches("\\{\"type\":\"(GENERAL|GPS)\",\"version\":\"v1\"}"));
    }

    @Test
    void aWithdrawnAccountCanStillDeleteItself() {
        Institution inst = institution(unique("Consent"));
        User u = user("deleter");
        member(u, inst, Role.STUDENT);
        call("POST", "/api/consent/withdraw", GENERAL, login(u));
        assertThat(call("DELETE", "/api/users/me", java.util.Map.of("password", PASSWORD), login(u)).status()).isBetween(200, 204);
        assertThat(reload(u).isDeleted()).isTrue();
    }

    @Test
    void doubleClicksAndTwoTabsRecordOnce() throws Exception {
        Institution inst = institution(unique("Consent"));
        User u = user("twice");
        member(u, inst, Role.STUDENT);

        // Withdraw twice: the second (from another tab, signed in again) changes nothing.
        assertThat(call("POST", "/api/consent/withdraw", GENERAL, login(u)).status()).isEqualTo(200);
        assertThat(call("POST", "/api/consent/withdraw", GENERAL, login(u)).status()).isEqualTo(200);
        assertThat(count(u.getPublicId(), AuditAction.CONSENT_WITHDRAWN, "GENERAL")).isEqualTo(1);

        // Give consent from two tabs at the same moment.
        String tab1 = login(u);
        String tab2 = signIn(u, "second-tab").text("accessToken");
        List<CompletableFuture<Resp>> clicks = List.of(
                CompletableFuture.supplyAsync(() -> call("POST", "/api/consent", give("GENERAL", "v1"), tab1)),
                CompletableFuture.supplyAsync(() -> call("POST", "/api/consent", give("GENERAL", "v1"), tab2)),
                CompletableFuture.supplyAsync(() -> call("POST", "/api/consent", give("GENERAL", "v1"), tab1)));
        for (var c : clicks) assertThat(c.get().status()).isEqualTo(200);
        assertThat(count(u.getPublicId(), AuditAction.CONSENT_GIVEN, "GENERAL")).isEqualTo(1);
    }

    // ── GPS (purpose-specific) ────────────────────────────────────────────

    @Test
    void gpsConsentIsRecordedOnlyAndWithdrawingItLocksNothing() {
        Institution inst = institution(unique("Consent"));
        User u = user("gps");
        member(u, inst, Role.STUDENT);
        Resp s = signIn(u, "phone");
        String t = s.text("accessToken");

        Resp given = call("POST", "/api/consent", give("GPS", "v1"), t);
        assertThat(given.status()).isEqualTo(200);
        assertThat(given.body().get("gpsConsentGiven").asBoolean()).isTrue();
        assertThat(call("POST", "/api/consent", give("GPS", "v1"), t).status()).isEqualTo(200); // repeat: no-op

        Resp out = call("POST", "/api/consent/withdraw", GPS, t);
        assertThat(out.body().get("gpsConsentGiven").asBoolean()).isFalse();
        assertThat(out.body().get("consentRequired").asBoolean()).isFalse();
        // Still signed in everywhere.
        assertThat(get("/api/auth/devices", t).status()).isEqualTo(200);
        assertThat(call("POST", "/api/auth/refresh", Map.of("refreshToken", s.text("refreshToken")), null).status())
                .isEqualTo(200);

        assertThat(count(u.getPublicId(), AuditAction.CONSENT_GIVEN, "GPS")).isEqualTo(1);
        assertThat(count(u.getPublicId(), AuditAction.CONSENT_WITHDRAWN, "GPS")).isEqualTo(1);
    }

    @Test
    void withdrawingGeneralConsentAlsoWithdrawsGpsAndGpsNeedsGeneralFirst() {
        Institution inst = institution(unique("Consent"));
        User u = user("gps2");
        member(u, inst, Role.STUDENT);
        assertThat(call("POST", "/api/consent", give("GPS", "v1"), login(u)).status()).isEqualTo(200);
        call("POST", "/api/consent/withdraw", GENERAL, login(u));
        assertThat(reload(u).isGpsConsentGiven()).isFalse();
        assertThat(count(u.getPublicId(), AuditAction.CONSENT_WITHDRAWN, "GPS")).isEqualTo(1);

        assertThat(call("POST", "/api/consent", give("GPS", "v1"), login(u)).status()).isEqualTo(409);
    }

    // ── Invites and institutions ──────────────────────────────────────────

    @Test
    void aWithdrawnUserWithAPendingInviteMustConsentBeforeAccepting() {
        Institution a = institution(unique("ConsentA"));
        Institution b = institution(unique("ConsentB"));
        User owner = user("ownerB");
        member(owner, b, Role.SUPER_ADMIN);
        User u = user("invited");
        member(u, a, Role.FACILITATOR);
        String raw = rawInvite(b, owner, u.getEmail(), Role.FACILITATOR);
        call("POST", "/api/consent/withdraw", GENERAL, login(u));

        // Not as a new account (it exists), and not while consent is withdrawn.
        assertThat(call("POST", "/api/auth/accept-invite",
                Map.of("token", raw, "password", PASSWORD, "consentGiven", true), null).status()).isEqualTo(409);
        String t = login(u);
        assertConsentRequired(call("POST", "/api/invites/accept", Map.of("token", raw), t));
        assertThat(membershipRepository.findByUserPublicIdAndInstitutionPublicId(u.getPublicId(), b.getPublicId()))
                .isEmpty();

        assertThat(call("POST", "/api/consent", give("GENERAL", "v1"), t).status()).isEqualTo(200);
        assertThat(call("POST", "/api/invites/accept", Map.of("token", raw), t).status()).isEqualTo(200);
    }

    @Test
    void consentIsOneStateAcrossEveryInstitution() {
        Institution a = institution(unique("ConsentA"));
        Institution b = institution(unique("ConsentB"));
        User u = user("multi");
        member(u, a, Role.STUDENT);
        member(u, b, Role.FACILITATOR);
        call("POST", "/api/consent/withdraw", GENERAL, tokenIn(u, a));

        String t = login(u);
        assertConsentRequired(switchTo(t, b));
        assertThat(call("POST", "/api/consent", give("GENERAL", "v1"), t).status()).isEqualTo(200);
        assertThat(switchTo(t, b).status()).isEqualTo(200);
        assertThat(switchTo(t, a).status()).isEqualTo(200);
    }
}
