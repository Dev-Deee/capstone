package com.dayo.capstone.cadence.common.sms;

import lombok.extern.slf4j.Slf4j;

/**
 * Sends nothing. For local development and tests only. It logs the masked
 * number and the message length, never the body: a text can carry a
 * verification code or an invite code.
 */
@Slf4j
public class LogSmsSender implements SmsSender {

    @Override
    public String name() {
        return "log";
    }

    @Override
    public boolean delivers() {
        return false;
    }

    @Override
    public void send(String toPhoneNumber, String body) {
        log.info("SMS (log provider — not sent): to={}, length={}", PhoneMask.mask(toPhoneNumber),
                body == null ? 0 : body.length());
    }
}
