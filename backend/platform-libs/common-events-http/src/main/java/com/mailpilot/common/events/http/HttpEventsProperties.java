package com.mailpilot.common.events.http;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.events.http.*}: pushing outbox events to other services over signed HTTP. A
 * local-development stand-in for RabbitMQ (D-04), same pattern as the HRMS reference (ADR 0003 there).
 * Never enable it together with {@code mailpilot.messaging.enabled}.
 *
 * @param enabled turn the transport and the receiver on
 * @param source this service's name, sent with every push and checked by receivers
 * @param subscriptions services this service pushes events to
 * @param receiver sender name → shared HMAC secret; an empty map disables {@code POST /internal/events}
 */
@ConfigurationProperties("mailpilot.events.http")
public record HttpEventsProperties(
        @DefaultValue("false") boolean enabled,
        String source,
        List<Subscription> subscriptions,
        Map<String, String> receiver,
        @DefaultValue("5m") Duration maxClockSkew,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout) {

    public HttpEventsProperties {
        subscriptions = subscriptions == null ? List.of() : List.copyOf(subscriptions);
        receiver = receiver == null ? Map.of() : Map.copyOf(receiver);
    }

    /**
     * @param name subscriber name, for logs
     * @param url the subscriber's {@code /internal/events} endpoint
     * @param eventTypes exact event types this subscriber consumes
     * @param secret shared HMAC secret (environment / secret store; local default only in the local profile)
     */
    public record Subscription(String name, String url, List<String> eventTypes, String secret) {

        public Subscription {
            eventTypes = eventTypes == null ? List.of() : List.copyOf(eventTypes);
        }
    }
}
