package com.mailpilot.common.events.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.outbox.InboundEventStore;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.MailPilotException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /internal/events}: receives events pushed by other services. Authenticated by HMAC
 * signature (not a user token), validated, stored in the local outbox and acknowledged with 202.
 * Never routed by the gateway; services must list it in {@code mailpilot.security.public-paths}.
 */
@RestController
public class InboundEventController {

    public static final String PATH = "/internal/events";
    public static final String INVALID_SIGNATURE = "INVALID_SIGNATURE";

    private static final Logger log = LoggerFactory.getLogger(InboundEventController.class);
    private static final Pattern TYPE = Pattern.compile("^[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*){2,}\\.v[0-9]+$");

    private final HttpEventsProperties.Receiver config;
    private final InboundEventStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public InboundEventController(
            HttpEventsProperties.Receiver config, InboundEventStore store, ObjectMapper mapper, Clock clock) {
        this.config = config;
        this.store = store;
        this.mapper = mapper;
        this.clock = clock;
    }

    public record Receipt(UUID eventId, boolean duplicate) {}

    @PostMapping(PATH)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Receipt> receive(
            @RequestHeader(value = EventSignature.SOURCE_HEADER, required = false) String source,
            @RequestHeader(value = EventSignature.TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(value = EventSignature.SIGNATURE_HEADER, required = false) String signature,
            @RequestBody String body) {
        String secret = source == null ? null : config.secrets().get(source);
        if (!EventSignature.verify(secret, timestamp, signature, body, clock.instant(), config.maxClockSkew())) {
            log.warn("Rejected inbound event: bad or missing signature (claimed source {})", source);
            throw new InvalidSignatureException();
        }
        EventEnvelope event = parse(body);
        if (!source.equals(event.source())) {
            throw new InvalidSignatureException();
        }
        boolean stored = store.store(event);
        log.info("Received event {} ({}) from {}{}", event.id(), event.type(), source, stored ? "" : " (duplicate)");
        return ApiResponse.of(new Receipt(event.id(), !stored));
    }

    private EventEnvelope parse(String body) {
        EventEnvelope event;
        try {
            event = mapper.readValue(body, EventEnvelope.class);
        } catch (Exception e) {
            throw new BadRequestException(ErrorCodes.MALFORMED_REQUEST, "Event body is not a valid event envelope");
        }
        List<ApiFieldError> errors = new ArrayList<>();
        if (event.id() == null) {
            errors.add(new ApiFieldError("id", "REQUIRED", "is required"));
        }
        if (event.type() == null || !TYPE.matcher(event.type()).matches()) {
            errors.add(
                    new ApiFieldError("type", "INVALID_FORMAT", "must look like <service>.<aggregate>.<event>.v<n>"));
        }
        if (event.subject() == null || event.subject().isBlank()) {
            errors.add(new ApiFieldError("subject", "REQUIRED", "is required"));
        }
        if (event.time() == null) {
            errors.add(new ApiFieldError("time", "REQUIRED", "is required"));
        }
        if (event.data() == null) {
            errors.add(new ApiFieldError("data", "REQUIRED", "is required"));
        }
        if (!errors.isEmpty()) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Invalid event envelope", errors);
        }
        return event;
    }

    /** 401: the sender is unknown or the signature does not match. */
    static class InvalidSignatureException extends MailPilotException {
        InvalidSignatureException() {
            super(HttpStatus.UNAUTHORIZED, INVALID_SIGNATURE, "Event signature is missing or invalid", List.of());
        }
    }
}
