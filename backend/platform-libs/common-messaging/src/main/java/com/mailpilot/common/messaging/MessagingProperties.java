package com.mailpilot.common.messaging;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code mailpilot.messaging.*}.
 *
 * @param enabled        connect to RabbitMQ and relay outbox events (off until a broker is available)
 * @param confirmTimeout longest wait for a publisher confirm
 */
@ConfigurationProperties("mailpilot.messaging")
public record MessagingProperties(Boolean enabled, Duration confirmTimeout) {

    public MessagingProperties {
        enabled = enabled != null && enabled;
        confirmTimeout = confirmTimeout == null ? Duration.ofSeconds(10) : confirmTimeout;
    }
}
