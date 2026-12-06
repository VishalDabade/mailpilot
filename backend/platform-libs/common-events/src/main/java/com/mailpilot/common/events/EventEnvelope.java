package com.mailpilot.common.events;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/**
 * Envelope of every domain event (plan 21.2). Events carry ids and minimal data; consumers fetch
 * more if they need it. Schema changes are additive; a breaking change publishes a new {@code version}.
 *
 * @param eventId     UUID v7; consumers dedupe on it
 * @param type        PascalCase event name, e.g. {@code CampaignApproved}; also the RabbitMQ routing key
 * @param tenantId    null only for platform-level events
 */
public record EventEnvelope(
        UUID eventId,
        String type,
        int version,
        Instant occurredAt,
        String aggregateType,
        UUID aggregateId,
        UUID tenantId,
        UUID workspaceId,
        UUID actor,
        String traceId,
        JsonNode payload) {}
