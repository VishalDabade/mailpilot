package com.mailpilot.identity.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A permission of the catalog as stored: what the code catalog says, plus the status an administrator
 * chooses. An INACTIVE permission is held by nobody, Super Admin included, until it is switched on again.
 */
@Entity
@Table(name = "permission")
public class Permission {

    public enum Status {
        ACTIVE,
        INACTIVE
    }

    /** Switching these off could leave nobody able to switch them on again. */
    public static final String LOCKED_MODULE = "access";

    @Id
    @Column(length = 100)
    private String code;

    @Column(nullable = false, length = 40)
    private String module;

    @Column(nullable = false, length = 40)
    private String submodule;

    @Column(nullable = false, length = 40)
    private String action;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(name = "own_scope", nullable = false)
    private boolean ownScope;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "updated_by", columnDefinition = "uuid")
    private UUID updatedBy;

    protected Permission() {}

    public Permission(PermissionCatalog.Permission entry, int sortOrder) {
        this.code = entry.code();
        follow(entry, sortOrder);
    }

    /**
     * Takes over what the code catalog says; the status stays as the administrators set it.
     *
     * @return whether anything changed
     */
    public boolean follow(PermissionCatalog.Permission entry, int order) {
        boolean changed = !entry.module().equals(module)
                || !entry.submodule().equals(submodule)
                || !entry.action().equals(action)
                || !entry.name().equals(name)
                || !entry.description().equals(description)
                || entry.ownScope() != ownScope
                || order != sortOrder;
        module = entry.module();
        submodule = entry.submodule();
        action = entry.action();
        name = entry.name();
        description = entry.description();
        ownScope = entry.ownScope();
        sortOrder = order;
        return changed;
    }

    public boolean isLocked() {
        return module.equals(LOCKED_MODULE);
    }

    /** @return whether the status changed */
    public boolean changeStatus(Status newStatus, UUID by, Instant now) {
        if (isLocked() && newStatus == Status.INACTIVE) {
            throw new IllegalStateException("Permissions of the access module cannot be switched off");
        }
        if (status == newStatus) {
            return false;
        }
        status = newStatus;
        updatedBy = by;
        updatedAt = now;
        return true;
    }

    public String getCode() {
        return code;
    }

    public String getModule() {
        return module;
    }

    public String getSubmodule() {
        return submodule;
    }

    public String getAction() {
        return action;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isOwnScope() {
        return ownScope;
    }

    public Status getStatus() {
        return status;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }
}
