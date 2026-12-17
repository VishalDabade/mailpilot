package com.mailpilot.common.audit.event;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * What changed, on which record, by whom. Sent through the outbox to the
 * service that keeps the audit trail, which stores it append-only.
 *
 * @param changes changed fields only, in declaration order; noise fields (version, updated_*) excluded
 */
public record AuditEvent(
        UUID eventId,
        AuditAction action,
        String entityType,
        String entityId,
        UUID actorId,
        String traceId,
        Instant occurredAt,
        Map<String, FieldChange> changes,
        String actorName) {

    public AuditEvent {
        changes = Map.copyOf(changes);
    }
}
