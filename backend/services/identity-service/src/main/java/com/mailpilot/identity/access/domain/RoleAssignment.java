package com.mailpilot.identity.access.domain;

import com.mailpilot.common.tenant.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A role given to a user tenant-wide or in one workspace (or brand), optionally until a date (plan
 * 9.3, temporary access). Tenant-owned but also used for platform roles (tenant null), so it is
 * protected by the SQL tenant guard ({@code extra-tables}) instead of {@code @TenantId}: every query
 * must name the tenant.
 */
@Entity
@Table(name = "role_assignment")
public class RoleAssignment extends AuditedEntity {

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false, updatable = false)
    private Role role;

    @Column(name = "workspace_id", updatable = false)
    private UUID workspaceId;

    @Column(name = "brand_id", updatable = false)
    private UUID brandId;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "granted_by", updatable = false)
    private UUID grantedBy;

    protected RoleAssignment() {}

    public RoleAssignment(UUID tenantId, UUID userId, Role role, UUID workspaceId, Instant expiresAt, UUID grantedBy) {
        if (role.getTenantId() != null && !role.getTenantId().equals(tenantId)) {
            throw new IllegalArgumentException("A tenant role can only be assigned inside its own tenant");
        }
        this.tenantId = tenantId;
        this.userId = userId;
        this.role = role;
        this.workspaceId = workspaceId;
        this.expiresAt = expiresAt;
        this.grantedBy = grantedBy;
    }

    public boolean isActive(Instant now) {
        return expiresAt == null || expiresAt.isAfter(now);
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public UUID getUserId() {
        return userId;
    }

    public Role getRole() {
        return role;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
