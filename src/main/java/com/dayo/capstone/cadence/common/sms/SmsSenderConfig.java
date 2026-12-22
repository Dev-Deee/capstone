package com.dayo.capstone.cadence.common.sms;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Picks the SmsSender from SMS_PROVIDER. Only "log" exists today (no provider
 * has been chosen yet), so nothing reaches a phone. An unknown value fails
 * startup rather than silently sending nothing.
 */
@Slf4j
@Configuration
public class SmsSenderConfig {

    @Bean
    public SmsSender smsSender(@Value("${app.sms.provider:log}") String provider) {
        SmsSender sender = choose(provider);
        log.info("SMS provider: {}{}", sender.name(), sender.delivers() ? "" : " (texts are not sent)");
        return sender;
    }

    static SmsSender choose(String provider) {
        String p = provider == null || provider.isBlank() ? "log" : provider.trim().toLowerCase();
        return switch (p) {
            case "log" -> new LogSmsSender();
            default -> throw new IllegalStateException("SMS_PROVIDER=" + p + " is not supported (supported: log)");
        };
    }
}
