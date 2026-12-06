package com.mailpilot.common.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/**
 * Base of every tenant-owned entity. Hibernate filters and fills {@code tenant_id} automatically
 * (plan 11.3). Inserting without a bound tenant fails.
 */
@MappedSuperclass
public abstract class TenantAuditedEntity extends AuditedEntity {

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    protected TenantAuditedEntity() {}

    /** For rows whose id is decided elsewhere. */
    protected TenantAuditedEntity(UUID id) {
        super(id);
    }

    @PrePersist
    void requireTenant() {
        TenantContext.requireTenantId();
    }

    public UUID getTenantId() {
        return tenantId;
    }
}
