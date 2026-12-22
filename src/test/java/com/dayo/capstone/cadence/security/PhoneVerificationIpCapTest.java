package com.dayo.capstone.cadence.security;

import com.dayo.capstone.cadence.common.sms.SmsSender;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Every test request comes from 127.0.0.1, so the per-IP cap gets a context of its own. */
@TestPropertySource(properties = {
        "app.phone-verification.enabled=true",
        "app.phone-verification.daily-cap-per-ip=2",
})
class PhoneVerificationIpCapTest extends IntegrationTestBase {

    @MockitoBean SmsSender sms;

    @Test
    void theDailyCapPerIpCoversDifferentAccounts() {
        when(sms.delivers()).thenReturn(true);
        Institution inst = institution(unique("IpCap"));
        int[] statuses = new int[3];
        for (int i = 0; i < 3; i++) {
            User u = user("ipcap");
            member(u, inst, Role.STUDENT);
            statuses[i] = call("POST", "/api/auth/send-phone-otp", Map.of(), tokenIn(u, inst)).status();
        }
        assertThat(statuses).containsExactly(204, 204, 429);
    }
}
