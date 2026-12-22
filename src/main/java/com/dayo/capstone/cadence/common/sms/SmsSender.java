package com.dayo.capstone.cadence.common.sms;

/**
 * One way of getting a text message out. Picked by SMS_PROVIDER (SmsSenderConfig),
 * like EmailSender. Only "log" exists until a real provider is chosen; a real one
 * is a new implementation plus a case in SmsSenderConfig, with no caller changes.
 */
public interface SmsSender {

    /** Short name for logs, e.g. "log". */
    String name();

    /** False for the log sender: nothing actually reaches a phone. */
    boolean delivers();

    void send(String toPhoneNumber, String body) throws SmsSendException;
}
