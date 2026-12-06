package com.mailpilot.identity.access.domain;

import com.mailpilot.common.tenant.AuditedEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A named set of permissions. System roles ({@code tenant_id} null) are the default templates of plan
 * 21.1 and platform roles; tenants add custom roles in a later slice.
 */
@Entity
@Table(name = "role")
public class Role extends AuditedEntity {

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    @Column(name = "code", nullable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "system_role", nullable = false)
    private boolean systemRole;

    @Column(name = "template_code")
    private String templateCode;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "role_permission", joinColumns = @JoinColumn(name = "role_id"))
    private Set<RoleGrant> grants = new HashSet<>();

    protected Role() {}

    public static Role system(String code, String name, String description) {
        Role role = new Role();
        role.code = code;
        role.name = name;
        role.description = description;
        role.systemRole = true;
        return role;
    }

    /** A role a company defines for itself (module 4.2). */
    public static Role custom(UUID tenantId, String code, String name, String description, Set<RoleGrant> grants) {
        Role role = new Role();
        role.tenantId = tenantId;
        role.code = code;
        role.systemRole = false;
        role.update(name, description, grants);
        return role;
    }

    public void update(String name, String description, Set<RoleGrant> grants) {
        this.name = name;
        this.description = description;
        this.grants.clear();
        this.grants.addAll(grants);
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isSystemRole() {
        return systemRole;
    }

    public Set<RoleGrant> getGrants() {
        return Set.copyOf(grants);
    }
}
