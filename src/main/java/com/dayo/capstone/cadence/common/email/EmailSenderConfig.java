package com.dayo.capstone.cadence.common.email;

import org.springframework.core.env.Profiles;
import org.springframework.core.env.Environment;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Duration;

/**
 * Picks the EmailSender from EMAIL_PROVIDER (log, smtp, brevo-api, resend-api, mailjet-api). Everything — provider, keys,
 * SMTP account, sender — comes from the environment (see the README's Email
 * section). A provider chosen without what it needs doesn't silently drop
 * mail: it falls back to the log sender with a loud WARN at startup. In the
 * prod profile the log sender (chosen, or fallen back to) refuses to start:
 * production must never write mail to the log instead of sending it.
 */
@Slf4j
@Configuration
public class EmailSenderConfig {

    @Bean
    public EmailSender emailSender(
            @Value("${app.email.provider:log}") String provider,
            @Value("${app.email.from-address:}") String fromAddress,
            @Value("${app.email.from-name:Cadence}") String fromName,
            @Value("${app.email.api-key:}") String apiKey,
            @Value("${app.email.api-secret:}") String apiSecret,
            @Value("${app.email.api-base-url:}") String apiBaseUrl,
            @Value("${app.email.timeout-ms:5000}") long timeoutMs,
            @Value("${spring.mail.username:}") String smtpUsername,
            JavaMailSender javaMailSender,
            Environment environment) {
        EmailSender sender = choose(provider, fromAddress, fromName, apiKey, apiSecret, apiBaseUrl,
                Duration.ofMillis(timeoutMs), smtpUsername, javaMailSender);
        requireRealSenderInProd(sender, environment);
        return sender;
    }

    static void requireRealSenderInProd(EmailSender sender, Environment environment) {
        if (sender instanceof LogEmailSender && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("The prod profile can't use the log email provider: set EMAIL_PROVIDER "
                    + "to a real provider, with everything it needs (see the README's Email section)");
        }
    }

    static EmailSender choose(String provider, String fromAddress, String fromName, String apiKey, String apiSecret,
                              String apiBaseUrl, Duration timeout, String smtpUsername, JavaMailSender javaMailSender) {
        String p = provider == null ? "log" : provider.trim().toLowerCase();
        EmailSender sender = switch (p) {
            case "smtp" -> {
                String from = blank(fromAddress) ? smtpUsername : fromAddress;
                if (blank(smtpUsername) || blank(from)) yield fallback(p, "MAIL_USERNAME (and MAIL_PASSWORD, MAIL_HOST) are not set");
                yield new SmtpEmailSender(javaMailSender, from, fromName);
            }
            case "brevo-api" -> blank(apiKey) || blank(fromAddress)
                    ? fallback(p, "EMAIL_API_KEY and EMAIL_FROM_ADDRESS are required")
                    : new BrevoApiEmailSender(blank(apiBaseUrl) ? BrevoApiEmailSender.DEFAULT_BASE_URL : apiBaseUrl,
                            apiKey, fromAddress, fromName, timeout);
            case "resend-api" -> blank(apiKey) || blank(fromAddress)
                    ? fallback(p, "EMAIL_API_KEY and EMAIL_FROM_ADDRESS are required")
                    : new ResendApiEmailSender(blank(apiBaseUrl) ? ResendApiEmailSender.DEFAULT_BASE_URL : apiBaseUrl,
                            apiKey, fromAddress, fromName, timeout);
            case "mailjet-api" -> blank(apiKey) || blank(apiSecret) || blank(fromAddress)
                    ? fallback(p, "EMAIL_API_KEY, EMAIL_API_SECRET and EMAIL_FROM_ADDRESS are required")
                    : new MailjetApiEmailSender(blank(apiBaseUrl) ? MailjetApiEmailSender.DEFAULT_BASE_URL : apiBaseUrl,
                            apiKey, apiSecret, fromAddress, fromName, timeout);
            case "log" -> new LogEmailSender();
            default -> fallback(p, "unknown provider (use log, smtp, brevo-api, resend-api or mailjet-api)");
        };
        log.info("Email provider: {}", sender.name());
        return sender;
    }

    private static EmailSender fallback(String provider, String why) {
        log.warn("EMAIL_PROVIDER={} can't be used: {}. NO EMAIL WILL BE SENT — falling back to the log provider.", provider, why);
        return new LogEmailSender();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
