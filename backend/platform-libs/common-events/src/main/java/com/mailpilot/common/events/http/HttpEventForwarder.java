package com.mailpilot.common.events.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Sends this service's own events to one subscriber. Runs as an ordinary outbox {@link EventHandler},
 * so a failed push (timeout, non-2xx) is retried with backoff and ends as DEAD after the maximum
 * attempts; a successful push is never repeated.
 */
public class HttpEventForwarder implements EventHandler {

    private static final Logger log = LoggerFactory.getLogger(HttpEventForwarder.class);

    private final HttpEventsProperties.Subscription subscription;
    private final String localSource;
    private final RestClient http;
    private final ObjectMapper mapper;
    private final Clock clock;

    public HttpEventForwarder(
            HttpEventsProperties.Subscription subscription,
            String localSource,
            RestClient http,
            ObjectMapper mapper,
            Clock clock) {
        if (subscription.name() == null || subscription.url() == null || subscription.eventTypes() == null) {
            throw new IllegalStateException(
                    "mailpilot.events.http.subscriptions entries need name, url and event-types");
        }
        this.subscription = subscription;
        this.localSource = localSource;
        this.http = http;
        this.mapper = mapper;
        this.clock = clock;
        EventSignature.sign(subscription.secret(), 0, ""); // fail fast on a missing/short secret
    }

    @Override
    public String name() {
        return "http:" + subscription.name();
    }

    @Override
    public boolean handles(String eventType) {
        return matches(subscription.eventTypes(), eventType);
    }

    static boolean matches(List<String> patterns, String eventType) {
        return patterns.stream()
                .anyMatch(p ->
                        p.endsWith("*") ? eventType.startsWith(p.substring(0, p.length() - 1)) : p.equals(eventType));
    }

    /** Writes nothing: the push to the other service is made without holding a database connection. */
    @Override
    public boolean transactional() {
        return false;
    }

    @Override
    public void handle(EventEnvelope event) throws Exception {
        if (!localSource.equals(event.source())) {
            return; // received from another service: never re-forward (no loops)
        }
        String body = mapper.writeValueAsString(event);
        long timestamp = clock.instant().getEpochSecond();
        http.post()
                .uri(subscription.url())
                .contentType(MediaType.APPLICATION_JSON)
                .header(EventSignature.SOURCE_HEADER, localSource)
                .header(EventSignature.TIMESTAMP_HEADER, Long.toString(timestamp))
                .header(EventSignature.SIGNATURE_HEADER, EventSignature.sign(subscription.secret(), timestamp, body))
                .body(body)
                .retrieve()
                .toBodilessEntity(); // non-2xx throws → outbox retry
        log.debug("Pushed event {} ({}) to {}", event.id(), event.type(), subscription.name());
    }
}
