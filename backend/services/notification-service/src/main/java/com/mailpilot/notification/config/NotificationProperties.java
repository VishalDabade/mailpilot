package com.mailpilot.notification.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mailpilot.notification")
public record NotificationProperties(@DefaultValue Mail mail, @DefaultValue Sender sender) {

    /**
     * @param mode {@code smtp} (spring.mail.*), {@code file} (local: .eml files) or {@code recording} (tests)
     * @param from sender address of platform emails
     * @param fileDirectory where {@code file} mode writes emails
     */
    public record Mail(@DefaultValue("smtp") String mode, String from, String fileDirectory) {}

    public record Sender(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("5s") Duration pollInterval,
            @DefaultValue("20") int batchSize,
            @DefaultValue("8") int maxAttempts) {}
}
