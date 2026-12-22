package com.dayo.capstone.cadence.security.service;

import com.dayo.capstone.cadence.common.sms.PhoneMask;
import com.dayo.capstone.cadence.common.sms.SmsSendException;
import com.dayo.capstone.cadence.common.sms.SmsSender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.Executor;

@Slf4j
@Service
public class DefaultSmsService implements SmsService {

    static final int MAX_ATTEMPTS = 3;

    private final SmsSender sender;
    private final Executor smsExecutor;
    private final long retryBackoffMs;

    public DefaultSmsService(SmsSender sender,
                             @Qualifier("smsExecutor") Executor smsExecutor,
                             @Value("${app.sms.retry-backoff-ms:1000}") long retryBackoffMs) {
        this.sender = sender;
        this.smsExecutor = smsExecutor;
        this.retryBackoffMs = retryBackoffMs;
    }

    @Override
    public boolean canDeliver() {
        return sender.delivers();
    }

    @Override
    public void sendOtp(String phoneNumber, String code, Runnable onFailure) {
        dispatch(phoneNumber, "Your Cadence verification code is " + code + ". It expires in 10 minutes.", onFailure);
    }

    @Override
    public void send(String phoneNumber, String message) {
        dispatch(phoneNumber, message, () -> {});
    }

    private void dispatch(String phoneNumber, String body, Runnable onFailure) {
        if (phoneNumber == null || phoneNumber.isBlank()) {
            log.warn("SMS not sent: no phone number");
            onFailure.run();
            return;
        }
        smsExecutor.execute(() -> {
            if (!deliver(phoneNumber, body)) {
                try {
                    onFailure.run();
                } catch (RuntimeException e) {
                    log.error("SMS failure handler failed: to={}", PhoneMask.mask(phoneNumber), e);
                }
            }
        });
    }

    private boolean deliver(String phoneNumber, String body) {
        String to = PhoneMask.mask(phoneNumber);
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                sender.send(phoneNumber, body);
                log.info("SMS sent: provider={}, to={}", sender.name(), to);
                return true;
            } catch (SmsSendException e) {
                boolean retry = e.isRetryable() && attempt < MAX_ATTEMPTS;
                log.error("SMS send failed: provider={}, to={}, attempt={}/{}, reason={}{}",
                        sender.name(), to, attempt, MAX_ATTEMPTS, e.getMessage(), retry ? " — retrying" : "");
                if (!retry) return false;
                sleep(retryBackoffMs * attempt);
            } catch (RuntimeException e) {
                log.error("SMS send failed unexpectedly: provider={}, to={}", sender.name(), to, e);
                return false;
            }
        }
        return false;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
