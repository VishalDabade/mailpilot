package com.mailpilot.common.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;

/**
 * A domain event as stored and delivered (ADR 0003, CloudEvents-style).
 *
 * @param type {@code <service>.<aggregate>.<what-happened>.v<n>}, e.g. {@code audience.contact.created.v1}
 * @param subject the aggregate it is about, e.g. {@code contact/0193f2c4-…}
 * @param data the payload; read it with {@link #dataAs(Class)}
 */
public record EventEnvelope(
        UUID id,
        String type,
        String source,
        String subject,
        Instant time,
        String correlationId,
        UUID actorId,
        JsonNode data) {

    private static final ObjectMapper READER =
            new ObjectMapper().findAndRegisterModules().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /**
     * The payload as a record/class. Unknown fields are ignored, so adding a field to an event
     * (a compatible change within the same version) never breaks existing handlers.
     */
    public <T> T dataAs(Class<T> type) {
        try {
            return READER.treeToValue(data, type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Event " + id + " (" + this.type + ") is not a " + type.getName(), e);
        }
    }
}
