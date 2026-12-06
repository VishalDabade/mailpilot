package com.mailpilot.common.events.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import java.time.Clock;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /internal/events}: events pushed by other services. Authenticated by HMAC signature,
 * not a user token, so services list the path in {@code mailpilot.security.public-paths}; the gateway
 * never routes it. The event is handled before answering: 202 means done (or already done), an error
 * makes the sender retry.
 */
@RestController
public class InboundEventController {

    public static final String PATH = "/internal/events";

    private static final Logger log = LoggerFactory.getLogger(InboundEventController.class);

    private final HttpEventsProperties properties;
    private final EventDispatcher dispatcher;
    private final ObjectMapper json;
    private final Clock clock;

    public InboundEventController(
            HttpEventsProperties properties, EventDispatcher dispatcher, ObjectMapper json, Clock clock) {
        this.properties = properties;
        this.dispatcher = dispatcher;
        this.json = json;
        this.clock = clock;
    }

    @PostMapping(PATH)
    public ResponseEntity<Map<String, Object>> receive(
            @RequestHeader(value = EventSignature.SOURCE_HEADER, required = false) String source,
            @RequestHeader(value = EventSignature.TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(value = EventSignature.SIGNATURE_HEADER, required = false) String signature,
            @RequestBody String body) {
        String secret = source == null ? null : properties.receiver().get(source);
        if (!EventSignature.verify(secret, timestamp, signature, body, clock.instant(), properties.maxClockSkew())) {
            log.warn("Rejected pushed event: bad or missing signature (claimed source {})", source);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "error", Map.of("code", "INVALID_SIGNATURE", "message", "Event signature is invalid")));
        }
        EventEnvelope event;
        try {
            event = json.readValue(body, EventEnvelope.class);
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", Map.of("code", "BAD_REQUEST", "message", "Not an event envelope")));
        }
        if (event.eventId() == null || event.type() == null || event.payload() == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", Map.of("code", "BAD_REQUEST", "message", "Incomplete event envelope")));
        }
        int handled = dispatcher.dispatch(event);
        log.info("Event {} ({}) from {}: {} handler(s) ran", event.eventId(), event.type(), source, handled);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("data", Map.of("handled", handled)));
    }
}
