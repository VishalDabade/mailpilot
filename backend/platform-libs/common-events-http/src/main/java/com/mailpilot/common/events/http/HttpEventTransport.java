package com.mailpilot.common.events.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventTransport;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Pushes an outbox event to every subscriber that consumes its type. Any failure (timeout, non-2xx)
 * throws, so the outbox relay retries the event with backoff; subscribers that already received it
 * skip the repeat (consumers deduplicate on event id).
 */
public class HttpEventTransport implements EventTransport {

    private static final Logger log = LoggerFactory.getLogger(HttpEventTransport.class);

    private final String source;
    private final List<HttpEventsProperties.Subscription> subscriptions;
    private final RestClient http;
    private final ObjectMapper json;
    private final Clock clock;

    public HttpEventTransport(
            String source,
            List<HttpEventsProperties.Subscription> subscriptions,
            RestClient http,
            ObjectMapper json,
            Clock clock) {
        if (source == null || source.isBlank()) {
            throw new IllegalStateException("mailpilot.events.http.source is required");
        }
        for (HttpEventsProperties.Subscription s : subscriptions) {
            if (s.name() == null || s.url() == null || s.eventTypes().isEmpty()) {
                throw new IllegalStateException("mailpilot.events.http.subscriptions need name, url and event-types");
            }
            EventSignature.sign(s.secret(), 0, ""); // fail fast on a missing or short secret
        }
        this.source = source;
        this.subscriptions = List.copyOf(subscriptions);
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void send(EventEnvelope envelope) throws Exception {
        String body = null;
        for (HttpEventsProperties.Subscription s : subscriptions) {
            if (!s.eventTypes().contains(envelope.type())) {
                continue;
            }
            body = body == null ? json.writeValueAsString(envelope) : body;
            long now = clock.instant().getEpochSecond();
            http.post()
                    .uri(s.url())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(EventSignature.SOURCE_HEADER, source)
                    .header(EventSignature.TIMESTAMP_HEADER, Long.toString(now))
                    .header(EventSignature.SIGNATURE_HEADER, EventSignature.sign(s.secret(), now, body))
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            log.debug("Pushed event {} ({}) to {}", envelope.eventId(), envelope.type(), s.name());
        }
    }
}
