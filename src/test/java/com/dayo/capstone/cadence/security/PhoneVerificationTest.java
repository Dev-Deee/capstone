package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.common.sms.SmsSendException;
import com.dayo.capstone.cadence.common.sms.SmsSender;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.security.model.PhoneVerificationToken;
import com.dayo.capstone.cadence.security.repository.PhoneVerificationTokenRepository;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Phone verification switched on, with a provider that "delivers" (mocked, so tests can read the code). */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "app.phone-verification.enabled=true",
        "app.phone-verification.daily-cap-per-number=3",
        "app.phone-verification.daily-cap-per-ip=100000",
})
class PhoneVerificationTest extends IntegrationTestBase {

    private static final Pattern CODE = Pattern.compile("\\b(\\d{6})\\b");

    @MockitoBean SmsSender sms;
    @Autowired PhoneVerificationTokenRepository tokens;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void provider() {
        when(sms.delivers()).thenReturn(true);
        when(sms.name()).thenReturn("test");
    }

    private User person;
    private String token;

    private void signedIn() {
        Institution inst = institution(unique("Phone"));
        person = user("phone");
        member(person, inst, Role.STUDENT);
        token = tokenIn(person, inst);
    }

    private String sendAndCapture() throws Exception {
        clearInvocations(sms);
        assertThat(call("POST", "/api/auth/send-phone-otp", Map.of(), token).status()).isEqualTo(204);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(sms, timeout(5000)).send(eq(person.getPhoneNumber()), body.capture());
        Matcher m = CODE.matcher(body.getValue());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private int verifyCode(String code) {
        return call("POST", "/api/auth/verify-phone-otp", Map.of("code", code), token).status();
    }

    // Lets the next send through the 60-second cooldown without waiting.
    // created_at isn't updatable through JPA, so this goes straight to the table.
    private void ageCodes() {
        jdbc.update("update phone_verification_token set created_at = created_at - interval '2' minute where user_id = ?",
                person.getId());
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    @Autowired com.dayo.capstone.cadence.security.service.PersonalDataHasher hasher;
    @Autowired com.dayo.capstone.cadence.security.service.JwtService jwtService;

    @Test
    void theNumberAndIpAreStoredAsKeyedHashes() throws Exception {
        signedIn();
        sendAndCapture();
        var stored = tokens.findByUser(userRepository.findById(person.getId()).orElseThrow()).getFirst();
        assertThat(stored.getPhoneHash()).isEqualTo(hasher.hash(person.getPhoneNumber()))
                .isNotEqualTo(jwtService.hashToken(person.getPhoneNumber()));
        assertThat(stored.getIpHash()).isNotBlank().isNotEqualTo(jwtService.hashToken("127.0.0.1"));
    }

    @Test
    void theRightCodeVerifiesTheNumberAndIsNeverLogged(CapturedOutput output) throws Exception {
        signedIn();
        assertThat(get("/api/users/me", token).body().get("phoneVerificationAvailable").asBoolean()).isTrue();
        String code = sendAndCapture();

        assertThat(verifyCode(code)).isEqualTo(204);
        assertThat(userRepository.findById(person.getId()).orElseThrow().isPhoneVerified()).isTrue();
        // The code works once only.
        assertThat(verifyCode(code)).isEqualTo(400);
        assertThat(output.getAll()).doesNotContain(code).doesNotContain(person.getPhoneNumber());
        // Stored hashed, never as the code itself.
        assertThat(tokens.findByUser(userRepository.findById(person.getId()).orElseThrow()))
                .allSatisfy(t -> assertThat(t.getTokenHash()).doesNotContain(code));
    }

    @Test
    void fiveWrongCodesCancelTheCode() throws Exception {
        signedIn();
        String code = sendAndCapture();
        for (int i = 0; i < 5; i++) assertThat(verifyCode(wrong(code))).isEqualTo(400);
        // Cancelled: even the right code no longer works.
        assertThat(verifyCode(code)).isEqualTo(400);
        assertThat(userRepository.findById(person.getId()).orElseThrow().isPhoneVerified()).isFalse();
    }

    @Test
    void fourWrongCodesStillLeaveTheRightOneWorking() throws Exception {
        signedIn();
        String code = sendAndCapture();
        for (int i = 0; i < 4; i++) assertThat(verifyCode(wrong(code))).isEqualTo(400);
        assertThat(verifyCode(code)).isEqualTo(204);
    }

    @Test
    void aSecondCodeWithinTheCooldownIsRefusedAndANewCodeReplacesTheOld() throws Exception {
        signedIn();
        String first = sendAndCapture();
        assertThat(call("POST", "/api/auth/send-phone-otp", Map.of(), token).status()).isEqualTo(429);

        ageCodes();
        String second = sendAndCapture();
        if (!first.equals(second)) assertThat(verifyCode(first)).isEqualTo(400);
        assertThat(verifyCode(second)).isEqualTo(204);
    }

    @Test
    void theDailyCapPerNumberStopsMoreSends() throws Exception {
        signedIn();
        for (int i = 0; i < 3; i++) {
            sendAndCapture();
            ageCodes();
        }
        assertThat(call("POST", "/api/auth/send-phone-otp", Map.of(), token).status()).isEqualTo(429);
    }

    @Test
    void changingTheNumberCancelsACodeSentToTheOldOne() throws Exception {
        Institution inst = institution(unique("Phone"));
        person = user("phone");
        member(person, inst, Role.STUDENT);
        token = tokenIn(person, inst);
        User admin = user("admin");
        member(admin, inst, Role.SUPER_ADMIN);
        String code = sendAndCapture();

        String newNumber = "+234" + String.format("%010d", System.nanoTime() % 10_000_000_000L);
        assertThat(call("PATCH", "/api/users/" + person.getPublicId(),
                Map.of("firstName", person.getFirstName(), "lastName", person.getLastName(), "phoneNumber", newNumber),
                tokenIn(admin, inst)).status()).isEqualTo(200);

        assertThat(verifyCode(code)).isEqualTo(400);
        assertThat(userRepository.findById(person.getId()).orElseThrow().isPhoneVerified()).isFalse();
    }

    // Every path that changes a number also cancels codes; this guards against one that forgets.
    @Test
    void aCodeOnlyVerifiesTheNumberItWasSentTo() throws Exception {
        signedIn();
        String code = sendAndCapture();
        jdbc.update("update app_user set phone_number = ? where id = ?",
                "+234" + String.format("%010d", System.nanoTime() % 10_000_000_000L), person.getId());
        assertThat(verifyCode(code)).isEqualTo(400);
        assertThat(userRepository.findById(person.getId()).orElseThrow().isPhoneVerified()).isFalse();
    }

    @Test
    void whenTheProviderFailsTheCodeIsCancelledAndTheUserCanRetryAtOnce() throws Exception {
        signedIn();
        doThrow(new SmsSendException("provider down", false, null)).when(sms).send(anyString(), anyString());
        assertThat(call("POST", "/api/auth/send-phone-otp", Map.of(), token).status()).isEqualTo(204);
        verify(sms, timeout(5000)).send(anyString(), anyString());
        User me = userRepository.findById(person.getId()).orElseThrow();
        // The failure handler runs after the send; wait for it.
        long until = System.currentTimeMillis() + 5000;
        List<PhoneVerificationToken> mine = tokens.findByUser(me);
        while (System.currentTimeMillis() < until && !mine.stream().allMatch(PhoneVerificationToken::isSendFailed)) {
            Thread.sleep(50);
            mine = tokens.findByUser(me);
        }
        assertThat(mine).hasSize(1).allSatisfy(t -> {
            assertThat(t.isSendFailed()).isTrue();
            assertThat(t.isValid()).isFalse();
        });

        // Not held back by the cooldown: a failed send doesn't count.
        doNothing().when(sms).send(anyString(), anyString());
        String code = sendAndCapture();
        assertThat(verifyCode(code)).isEqualTo(204);
    }

    @Test
    void anAlreadyVerifiedNumberIsNotSentAnotherCode() throws Exception {
        signedIn();
        assertThat(verifyCode(sendAndCapture())).isEqualTo(204);
        clearInvocations(sms);
        assertThat(call("POST", "/api/auth/send-phone-otp", Map.of(), token).status()).isEqualTo(409);
        verify(sms, after(300).never()).send(anyString(), anyString());
    }
}
