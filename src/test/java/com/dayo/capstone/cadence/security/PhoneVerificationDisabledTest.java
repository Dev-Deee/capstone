package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The default: phone verification off and SMS_PROVIDER=log, as in production today. */
class PhoneVerificationDisabledTest extends IntegrationTestBase {

    @Test
    void verificationIsUnavailableAndSaysSo() {
        Institution inst = institution(unique("NoSms"));
        User u = user("nosms");
        member(u, inst, Role.STUDENT);
        String t = tokenIn(u, inst);

        assertThat(get("/api/users/me", t).body().get("phoneVerificationAvailable").asBoolean()).isFalse();
        assertThat(call("POST", "/api/auth/send-phone-otp", Map.of(), t).status()).isEqualTo(409);
        assertThat(call("POST", "/api/auth/verify-phone-otp", Map.of("code", "123456"), t).status()).isEqualTo(409);
        // Nothing else depends on a verified number: sign-in by phone still works.
        assertThat(call("POST", "/api/auth/login", Map.of("identifier", u.getPhoneNumber(), "password", PASSWORD), null)
                .status()).isEqualTo(200);
    }

    @Test
    void inviteCodesCantBeTextedWhenNoTextCanArrive() {
        Institution inst = institution(unique("NoSms"));
        User admin = user("admin");
        member(admin, inst, Role.SUPER_ADMIN);
        String t = tokenIn(admin, inst);
        var cohort = cohort(inst);
        String codeId = call("POST", "/api/cohorts/invite-codes", Map.of("cohortPublicId", cohort.getPublicId()), t)
                .text("publicId");

        var texts = call("POST", "/api/cohorts/invite-codes/" + codeId + "/send",
                Map.of("phoneNumbers", List.of("+2348012345678")), t);
        assertThat(texts.status()).isEqualTo(409);
        assertThat(texts.message()).contains("Texting isn't available");
        // Email still works.
        assertThat(call("POST", "/api/cohorts/invite-codes/" + codeId + "/send",
                Map.of("emails", List.of("someone@example.com")), t).status()).isEqualTo(200);
    }
}
