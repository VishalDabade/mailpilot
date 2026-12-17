package com.mailpilot.common.events.http;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.events.http.*}: pushing outbox events to other services over HTTP (ADR 0003).
 *
 * @param subscriptions services this service sends events to
 * @param receiver accepting events from other services
 * @param connectTimeout connection timeout for pushes
 * @param readTimeout response timeout for pushes
 */
@ConfigurationProperties("mailpilot.events.http")
public record HttpEventsProperties(
        List<Subscription> subscriptions,
        @DefaultValue Receiver receiver,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout) {

    public HttpEventsProperties {
        subscriptions = subscriptions == null ? List.of() : List.copyOf(subscriptions);
    }

    /**
     * @param name subscriber name (stable: it is part of the idempotency key)
     * @param url the subscriber's {@code /internal/events} endpoint
     * @param eventTypes exact types or prefixes ending in {@code *}, e.g. {@code audience.contact.*}
     * @param secret shared HMAC secret, from the secrets manager outside local development
     */
    public record Subscription(String name, String url, List<String> eventTypes, String secret) {}

    /**
     * @param enabled expose {@code POST /internal/events}
     * @param secrets sending service name → its shared HMAC secret; unknown senders are rejected
     * @param maxClockSkew how old a signed request may be (replay protection)
     */
    public record Receiver(
            @DefaultValue("false") boolean enabled,
            Map<String, String> secrets,
            @DefaultValue("5m") Duration maxClockSkew) {

        public Receiver {
            secrets = secrets == null ? Map.of() : Map.copyOf(secrets);
        }
    }
}
