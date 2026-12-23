package com.dayo.capstone.cadence.common.sms;

import com.dayo.capstone.cadence.security.repository.PhoneVerificationTokenRepository;
import com.dayo.capstone.cadence.security.service.DefaultSmsService;
import com.dayo.capstone.cadence.security.service.JwtService;
import com.dayo.capstone.cadence.security.service.PhoneVerificationService;
import com.dayo.capstone.cadence.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@ExtendWith(OutputCaptureExtension.class)
class SmsSendingTest {

    private static final Executor SAME_THREAD = Runnable::run;

    @Test
    void onlyTheLogProviderExistsAndAnUnknownOneFailsStartup() {
        assertThat(SmsSenderConfig.choose(null)).isInstanceOf(LogSmsSender.class);
        assertThat(SmsSenderConfig.choose(" LOG ").delivers()).isFalse();
        assertThatThrownBy(() -> SmsSenderConfig.choose("termii")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void numbersAreMaskedToTheirLastThreeDigits() {
        assertThat(PhoneMask.mask("+2348012345678")).isEqualTo("+234*******678").doesNotContain("8012345");
        assertThat(PhoneMask.mask("08012345678")).isEqualTo("********678");
        assertThat(PhoneMask.mask(null)).isEqualTo("(none)");
    }

    @Test
    void theLogProviderNeverLogsTheMessageOrTheFullNumber(CapturedOutput out) {
        new DefaultSmsService(new LogSmsSender(), SAME_THREAD, 0).sendOtp("+2348012345678", "493817", () -> {});
        assertThat(out.getAll()).contains("+234*******678").doesNotContain("493817").doesNotContain("+2348012345678");
    }

    @Test
    void aTimeoutIsRetriedAndAPermanentFailureRunsTheFailureHandler(CapturedOutput out) {
        AtomicInteger calls = new AtomicInteger();
        SmsSender flaky = sender((to, body) -> {
            if (calls.incrementAndGet() < 3) throw new SmsSendException("timeout", true, null);
        });
        AtomicBoolean failed = new AtomicBoolean();
        new DefaultSmsService(flaky, SAME_THREAD, 0).sendOtp("+2348012345678", "111222", () -> failed.set(true));
        assertThat(calls).hasValue(3);
        assertThat(failed).isFalse();

        calls.set(0);
        SmsSender refused = sender((to, body) -> {
            calls.incrementAndGet();
            throw new SmsSendException("invalid number", false, null);
        });
        new DefaultSmsService(refused, SAME_THREAD, 0).sendOtp("+2348012345678", "333444", () -> failed.set(true));
        assertThat(calls).hasValue(1);
        assertThat(failed).isTrue();
        assertThat(out.getAll()).doesNotContain("111222").doesNotContain("333444");
    }

    @Test
    void prodRefusesToStartWithVerificationOnAndNoRealProvider() {
        PhoneVerificationService prodOn = service(new MockEnvironment().withProperty("x", "y"), "prod", true);
        assertThatThrownBy(() -> invokeCheck(prodOn)).hasMessageContaining("PHONE_VERIFICATION_ENABLED");
        // Off in prod, or on outside prod: starts (with a warning in dev).
        invokeCheck(service(new MockEnvironment(), "prod", false));
        invokeCheck(service(new MockEnvironment(), null, true));
    }

    private static PhoneVerificationService service(MockEnvironment env, String profile, boolean enabled) {
        if (profile != null) env.setActiveProfiles(profile);
        return new PhoneVerificationService(mock(PhoneVerificationTokenRepository.class), mock(UserRepository.class),
                new DefaultSmsService(new LogSmsSender(), SAME_THREAD, 0), mock(JwtService.class),
                mock(TransactionTemplate.class), env, mock(com.dayo.capstone.cadence.security.service.PersonalDataHasher.class),
                enabled, Duration.ofMinutes(10), 5, Duration.ofSeconds(60), 5, 20);
    }

    private static void invokeCheck(PhoneVerificationService s) {
        try {
            var m = PhoneVerificationService.class.getDeclaredMethod("checkConfiguration");
            m.setAccessible(true);
            m.invoke(s);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw (RuntimeException) e.getCause();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    interface Send {
        void send(String to, String body) throws SmsSendException;
    }

    private static SmsSender sender(Send s) {
        return new SmsSender() {
            public String name() { return "test"; }
            public boolean delivers() { return true; }
            public void send(String to, String body) throws SmsSendException { s.send(to, body); }
        };
    }
}
