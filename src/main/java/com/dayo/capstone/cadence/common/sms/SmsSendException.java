package com.dayo.capstone.cadence.common.sms;

/** A provider refused or failed a send. Retryable for timeouts and 5xx, not for a bad number. */
public class SmsSendException extends Exception {

    private final boolean retryable;

    public SmsSendException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
