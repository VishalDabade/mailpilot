package com.mailpilot.identity.access.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.util.Objects;

/** One permission a role grants, with its scope ({@code role_permission} row). */
@Embeddable
public class RoleGrant {

    @Column(name = "permission", nullable = false, length = 100)
    private String permission;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 16)
    private PermissionScope scope;

    protected RoleGrant() {}

    public RoleGrant(String permission, PermissionScope scope) {
        this.permission = permission;
        this.scope = scope;
    }

    public String getPermission() {
        return permission;
    }

    public PermissionScope getScope() {
        return scope;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RoleGrant g && g.permission.equals(permission) && g.scope == scope;
    }

    @Override
    public int hashCode() {
        return Objects.hash(permission, scope);
    }
}
