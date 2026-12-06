package com.mailpilot.common.tenant;

import com.mailpilot.common.web.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * Base of every entity: UUID v7 id (BINARY(16) in MySQL), audit columns and optimistic locking.
 * The nullable {@code version} lets Spring Data detect new entities without an extra SELECT.
 */
@MappedSuperclass
public abstract class AuditedEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id = UuidV7.next();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected AuditedEntity() {}

    /** For rows whose id is decided elsewhere (e.g. a tenant id created at sign-up). */
    protected AuditedEntity(UUID id) {
        this.id = java.util.Objects.requireNonNull(id);
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        createdBy = TenantContext.actorId().orElse(null);
        updatedAt = createdAt;
        updatedBy = createdBy;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
        updatedBy = TenantContext.actorId().orElse(null);
    }

    public UUID getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public Long getVersion() {
        return version;
    }
}
