package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.security.service.PersonalDataHasher;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Item 9: phone and IP hashes are HMAC-SHA256 with a server secret, required in prod. */
class PersonalDataHasherTest {

    private static final String SECRET = "a-test-secret-that-is-long-enough-123";

    private static PersonalDataHasher started(String secret, String... profiles) throws Exception {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        PersonalDataHasher h = new PersonalDataHasher(env, secret);
        Method init = PersonalDataHasher.class.getDeclaredMethod("init");
        init.setAccessible(true);
        try {
            init.invoke(h);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw (Exception) e.getCause();
        }
        return h;
    }

    private static String hmac(String secret, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void hashesAreKeyedHmacNotPlainSha256() throws Exception {
        String phone = "+2348012345678";
        String h = started(SECRET, "prod").hash(phone);
        assertThat(h).isEqualTo(hmac(SECRET, phone));
        String plain = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(phone.getBytes(StandardCharsets.UTF_8)));
        assertThat(h).isNotEqualTo(plain);
        assertThat(started(SECRET + "x", "prod").hash(phone)).isNotEqualTo(h);
        assertThat(started(SECRET, "prod").hash(phone)).isEqualTo(h);
    }

    @Test
    void prodRefusesToStartWithoutALongEnoughSecret() {
        assertThatThrownBy(() -> started("", "prod")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PII_HASH_SECRET");
        assertThatThrownBy(() -> started("too-short", "prod")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void elsewhereAMissingSecretFallsBackToTheDevelopmentKey() throws Exception {
        assertThat(started("").hash("1.2.3.4")).isEqualTo(started("", "local").hash("1.2.3.4"))
                .isNotEqualTo(started(SECRET).hash("1.2.3.4"));
    }
}
