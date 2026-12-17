package com.mailpilot.platform.audit.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the audit log APIs return (never entities). */
public final class AuditViews {

    private AuditViews() {}

    /** One changed field; values are shown as text, hidden ones as "***". */
    public record Change(String field, Object before, Object after) {}

    /**
     * @param actorName the name when the change was made; "System" for the system itself
     * @param source the service that made the change
     */
    public record EntryView(
            UUID id,
            Instant occurredAt,
            UUID actorId,
            String actorName,
            String action,
            String entityType,
            String entityId,
            String source,
            String traceId,
            List<Change> changes) {}

    public record Actor(UUID id, String name) {}

    /** The values the screen's filters offer. */
    public record FilterOptions(List<String> actions, List<String> entityTypes, List<Actor> actors) {}

    /**
     * An audit event as a service sent it.
     *
     * @param changes field → before/after, in the service's order
     */
    public record Incoming(
            UUID id,
            Instant occurredAt,
            String source,
            String action,
            String entityType,
            String entityId,
            UUID actorId,
            String actorName,
            String traceId,
            List<Change> changes) {}
}
