package com.mailpilot.platform.audit.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.audit.event.OutboxAuditEventPublisher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.platform.audit.application.AuditLogService;
import com.mailpilot.platform.audit.application.AuditViews.Change;
import com.mailpilot.platform.audit.application.AuditViews.Incoming;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Puts every audit event into the audit log: this service's own, and those other services push to
 * {@code /internal/events} (they land in this service's outbox first). A failure retries with backoff.
 */
@Component
class AuditEventHandler implements EventHandler {

    private final AuditLogService log;

    AuditEventHandler(AuditLogService log) {
        this.log = log;
    }

    @Override
    public String name() {
        return "audit-log";
    }

    @Override
    public boolean handles(String eventType) {
        return OutboxAuditEventPublisher.EVENT_TYPE.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode data = event.data();
        log.record(new Incoming(
                uuid(data.path("eventId"), event.id()),
                instant(data.path("occurredAt"), event.time()),
                event.source(),
                text(data.path("action")),
                text(data.path("entityType")),
                text(data.path("entityId")),
                uuid(data.path("actorId"), event.actorId()),
                text(data.path("actorName")),
                text(data.path("traceId")),
                changes(data.path("changes"))));
    }

    /** {field: {before, after}} → a list in the order sent. */
    private static List<Change> changes(JsonNode node) {
        List<Change> changes = new ArrayList<>();
        node.properties()
                .forEach(e -> changes.add(new Change(
                        e.getKey(),
                        value(e.getValue().get("before")),
                        value(e.getValue().get("after")))));
        return changes;
    }

    private static Object value(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        return node.isValueNode() ? node.asText() : node.toString();
    }

    private static String text(JsonNode node) {
        return node.isNull() || node.isMissingNode() ? null : node.asText();
    }

    private static UUID uuid(JsonNode node, UUID fallback) {
        String text = text(node);
        return text == null ? fallback : UUID.fromString(text);
    }

    private static Instant instant(JsonNode node, Instant fallback) {
        String text = text(node);
        return text == null ? fallback : Instant.parse(text);
    }
}
