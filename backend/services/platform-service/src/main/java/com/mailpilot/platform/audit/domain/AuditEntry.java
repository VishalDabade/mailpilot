package com.mailpilot.platform.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One line of the audit log: a change one service made to one record. Read-only here; entries are
 * added by {@link AuditEntryRepository#insertOnce} and the database refuses to change them.
 */
@Entity
@Immutable
@Table(name = "audit_entry")
public class AuditEntry {

    /** The system itself (start-up, scheduled jobs), as in common-audit's ActorContext. */
    public static final UUID SYSTEM = new UUID(0L, 1L);

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(nullable = false, length = 60)
    private String source;

    @Column(nullable = false, length = 20)
    private String action;

    @Column(name = "entity_type", nullable = false, length = 100)
    private String entityType;

    @Column(name = "entity_id", nullable = false, length = 100)
    private String entityId;

    @Column(name = "actor_id", columnDefinition = "uuid")
    private UUID actorId;

    @Column(name = "actor_name", length = 200)
    private String actorName;

    @Column(name = "trace_id", length = 100)
    private String traceId;

    /** [{field, before, after}], in the order the service listed them. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> changes;

    protected AuditEntry() {}

    public UUID getId() {
        return id;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public String getSource() {
        return source;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public String getEntityId() {
        return entityId;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getActorName() {
        return actorName;
    }

    public String getTraceId() {
        return traceId;
    }

    public List<Map<String, Object>> getChanges() {
        return changes == null ? List.of() : changes;
    }
}
