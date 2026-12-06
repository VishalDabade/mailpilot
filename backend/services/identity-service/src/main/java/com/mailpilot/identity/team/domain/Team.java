package com.mailpilot.identity.team.domain;

import com.mailpilot.common.tenant.TenantAuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A group of people (module 4.4). TEAM-scoped permissions ({@code perm@TEAM}) apply to records of the team. */
@Entity
@Table(name = "team")
public class Team extends TenantAuditedEntity {

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Team() {}

    public Team(String name, String description, UUID workspaceId, UUID ownerUserId) {
        update(name, description, workspaceId, ownerUserId);
    }

    public void update(String name, String description, UUID workspaceId, UUID ownerUserId) {
        this.name = name.strip();
        this.description = description == null || description.isBlank() ? null : description.strip();
        this.workspaceId = workspaceId;
        this.ownerUserId = ownerUserId;
    }

    public void delete(Instant at) {
        this.deletedAt = at;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public UUID getOwnerUserId() {
        return ownerUserId;
    }
}
