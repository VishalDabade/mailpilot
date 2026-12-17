package com.mailpilot.identity.account.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One change to who may do what. Never changed afterwards. */
@Entity
@Table(name = "permission_change")
public class PermissionChange {

    public enum TargetType {
        ROLE,
        USER,
        PERMISSION
    }

    public enum Change {
        /** A role was created or deleted (ROLE). */
        ROLE_CREATED,
        ROLE_DELETED,
        /** A role's name or description changed (ROLE). */
        ROLE_RENAMED,
        /** A role or user exception gained, lost or changed the scope of a permission. */
        ADDED,
        REMOVED,
        SCOPE_CHANGED,
        /** A user exception (USER). */
        GRANTED,
        DENIED,
        EXCEPTION_REMOVED,
        /** A user gained or lost a role (USER); the role's name is in the detail. */
        ROLE_ASSIGNED,
        ROLE_UNASSIGNED,
        /** A permission was switched on or off for everyone (PERMISSION). */
        ACTIVATED,
        DEACTIVATED
    }

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "actor_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID actorId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, updatable = false, length = 12)
    private TargetType targetType;

    @Column(name = "target_id", nullable = false, updatable = false, length = 100)
    private String targetId;

    @Column(name = "target_name", nullable = false, updatable = false, length = 254)
    private String targetName;

    @Column(name = "permission", updatable = false, length = 100)
    private String permission;

    @Enumerated(EnumType.STRING)
    @Column(name = "change", nullable = false, updatable = false, length = 20)
    private Change change;

    @Column(name = "detail", updatable = false, length = 300)
    private String detail;

    protected PermissionChange() {}

    public PermissionChange(
            UUID actorId,
            Instant now,
            TargetType targetType,
            String targetId,
            String targetName,
            String permission,
            Change change,
            String detail) {
        this.id = UuidV7.generate();
        this.actorId = actorId;
        this.occurredAt = now;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetName = targetName.length() > 254 ? targetName.substring(0, 254) : targetName;
        this.permission = permission;
        this.change = change;
        this.detail = detail == null || detail.length() <= 300 ? detail : detail.substring(0, 300);
    }

    public UUID getId() {
        return id;
    }

    public UUID getActorId() {
        return actorId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public TargetType getTargetType() {
        return targetType;
    }

    public String getTargetId() {
        return targetId;
    }

    public String getTargetName() {
        return targetName;
    }

    public String getPermission() {
        return permission;
    }

    public Change getChange() {
        return change;
    }

    public String getDetail() {
        return detail;
    }
}
