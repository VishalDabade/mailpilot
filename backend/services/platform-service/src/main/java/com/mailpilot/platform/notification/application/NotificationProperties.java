package com.mailpilot.platform.notification.application;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.platform.notifications}
 *
 * @param appUrl the web app's address; links in emails start with it
 * @param mailFrom the sender of notification emails
 * @param batchSize emails sent per round of the worker
 */
@ConfigurationProperties("mailpilot.platform.notifications")
public record NotificationProperties(
        @DefaultValue("http://localhost:5173") URI appUrl,
        @DefaultValue("no-reply@mailpilot.local") String mailFrom,
        @DefaultValue("20") int batchSize) {}
