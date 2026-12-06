package com.mailpilot.platform.workspace.domain;

import com.mailpilot.common.tenant.TenantAuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Working boundary for marketing data (plan 6.4, module 2.2). Every tenant has one default workspace. */
@Entity
@Table(name = "workspace")
public class Workspace extends TenantAuditedEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "slug", nullable = false, updatable = false)
    private String slug;

    @Column(name = "is_default", nullable = false, updatable = false)
    private boolean defaultWorkspace;

    @Column(name = "time_zone", nullable = false)
    private String timeZone;

    @Column(name = "locale", nullable = false)
    private String locale;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Workspace() {}

    public Workspace(UUID id, String name, String slug, boolean defaultWorkspace, String timeZone, String locale) {
        super(id);
        this.name = name;
        this.slug = slug;
        this.defaultWorkspace = defaultWorkspace;
        this.timeZone = timeZone;
        this.locale = locale;
    }

    public void update(String name, String timeZone, String locale) {
        this.name = name;
        this.timeZone = timeZone;
        this.locale = locale;
    }

    public void delete(Instant at) {
        if (defaultWorkspace) {
            throw new IllegalStateException("The default workspace cannot be deleted");
        }
        this.deletedAt = at;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public boolean isDefaultWorkspace() {
        return defaultWorkspace;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public String getLocale() {
        return locale;
    }
}
