package com.mailpilot.audience.bulk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One change for many contacts, and how its run went. The contacts are fixed when it starts (in
 * contact_bulk_target); the run is updated with queries, not through the entity.
 */
@Entity
@Table(name = "contact_bulk_action")
public class BulkAction {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BulkActionType action;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> params = new LinkedHashMap<>();

    @Column(nullable = false, length = 500)
    private String description;

    @Column(nullable = false, length = 300)
    private String selection;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 9)
    private BulkStatus status;

    @Column(name = "total_count", nullable = false)
    private int totalCount;

    @Column(name = "next_position", nullable = false)
    private int nextPosition;

    @Column(name = "changed_count", nullable = false)
    private int changedCount;

    @Column(name = "skipped_count", nullable = false)
    private int skippedCount;

    @Column(length = 500)
    private String message;

    @Column(name = "cancel_requested", nullable = false)
    private boolean cancelRequested;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> actor = new LinkedHashMap<>();

    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    @Column(name = "owner_email", length = 254)
    private String ownerEmail;

    @Column(nullable = false)
    private boolean notify;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected BulkAction() {}

    // Checkstyle ParameterNumber: factory for a new record: one parameter per required column.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public static BulkAction queued(
            UUID id,
            BulkActionType action,
            Map<String, Object> params,
            String description,
            String selection,
            int total,
            Map<String, Object> actor,
            UUID createdBy,
            String ownerName,
            String ownerEmail,
            boolean notify,
            Instant now) {
        BulkAction b = new BulkAction();
        b.id = id;
        b.action = action;
        b.params = new LinkedHashMap<>(params);
        b.description = description;
        b.selection = selection;
        b.status = BulkStatus.QUEUED;
        b.totalCount = total;
        b.actor = new LinkedHashMap<>(actor);
        b.createdBy = createdBy;
        b.ownerName = ownerName;
        b.ownerEmail = ownerEmail;
        b.notify = notify;
        b.createdAt = now;
        return b;
    }

    public UUID getId() {
        return id;
    }

    public BulkActionType getAction() {
        return action;
    }

    public Map<String, Object> getParams() {
        return params;
    }

    public String getDescription() {
        return description;
    }

    public String getSelection() {
        return selection;
    }

    public BulkStatus getStatus() {
        return status;
    }

    public int getTotalCount() {
        return totalCount;
    }

    public int getNextPosition() {
        return nextPosition;
    }

    public int getChangedCount() {
        return changedCount;
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public String getMessage() {
        return message;
    }

    public boolean isCancelRequested() {
        return cancelRequested;
    }

    public Map<String, Object> getActor() {
        return actor;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public boolean isNotify() {
        return notify;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
