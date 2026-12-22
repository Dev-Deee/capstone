package com.dayo.capstone.cadence.security.service;

/**
 * Sends texts through the configured SmsSender, in the background with a small
 * retry (DefaultSmsService). Callers never see the provider, and nothing here
 * ever logs a message body: texts carry verification and invite codes.
 */
public interface SmsService {

    /** False when no real provider is configured (SMS_PROVIDER=log): a text would reach no one. */
    boolean canDeliver();

    /** A verification code. onFailure runs if every attempt fails, so the caller can cancel the code. */
    void sendOtp(String phoneNumber, String code, Runnable onFailure);

    void send(String phoneNumber, String message);
}
