package com.mailpilot.common.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.TraceIds;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records a domain event in {@code outbox_event} in the caller's transaction, so the event exists if
 * and only if the change commits (transactional outbox). Tenant, workspace, actor and trace id come
 * from the current context, never from the caller.
 */
public class OutboxEventPublisher {

    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Za-z0-9]{2,99}");

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public OutboxEventPublisher(JdbcClient jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public EventEnvelope publish(String type, int version, String aggregateType, UUID aggregateId, Object payload) {
        if (type == null || !TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("Event type must be PascalCase, e.g. CampaignApproved: " + type);
        }
        if (version < 1) {
            throw new IllegalArgumentException("Event version starts at 1");
        }
        if (aggregateType == null || aggregateType.isBlank()) {
            throw new IllegalArgumentException("Aggregate type is required");
        }
        JsonNode body = json.valueToTree(payload == null ? json.createObjectNode() : payload);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        EventEnvelope envelope = new EventEnvelope(
                UuidV7.next(),
                type,
                version,
                now,
                aggregateType,
                aggregateId,
                TenantContext.tenantId().orElse(null),
                TenantContext.workspaceId().orElse(null),
                TenantContext.actorId().orElse(null),
                TraceIds.current(),
                body);
        try {
            jdbc.sql(
                            """
                    INSERT INTO outbox_event (id, event_type, event_version, aggregate_type, aggregate_id, tenant_id,
                        workspace_id, actor_id, trace_id, payload, occurred_at, attempts, next_attempt_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)""")
                    .params(
                            UuidBytes.toBytes(envelope.eventId()),
                            type,
                            version,
                            aggregateType,
                            UuidBytes.toBytes(aggregateId),
                            UuidBytes.toBytes(envelope.tenantId()),
                            UuidBytes.toBytes(envelope.workspaceId()),
                            UuidBytes.toBytes(envelope.actor()),
                            envelope.traceId(),
                            json.writeValueAsString(body),
                            Timestamp.from(now),
                            Timestamp.from(now))
                    .update();
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Event payload cannot be written as JSON", e);
        }
        return envelope;
    }
}
