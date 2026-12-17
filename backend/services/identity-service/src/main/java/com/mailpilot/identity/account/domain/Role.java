package com.mailpilot.identity.account.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.hibernate.annotations.SQLRestriction;

/**
 * A named set of permissions, each granted for every record (ALL) or only the user's own (OWN). The five
 * default roles follow the code's templates and cannot be edited; administrators create custom roles.
 */
@Entity
@Table(name = "role")
@SoftDeletable
@SQLRestriction("deleted_at IS NULL")
public class Role extends AuditedEntity {

    public static final String ALL = "ALL";
    public static final String OWN = "OWN";

    @Column(nullable = false, length = 60, updatable = false)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(name = "system_role", nullable = false)
    private boolean systemRole;

    /** Permission → scope. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "role_permission", joinColumns = @JoinColumn(name = "role_id"))
    @MapKeyColumn(name = "permission", length = 100)
    @Column(name = "scope", length = 10, nullable = false)
    private Map<String, String> permissions = new HashMap<>();

    protected Role() {}

    private Role(String code, String name, String description, boolean systemRole) {
        this.code = code;
        this.name = name;
        this.description = description;
        this.systemRole = systemRole;
    }

    /** A default role; its permissions follow {@link RoleTemplates} (see {@link #followTemplate}). */
    public static Role system(String code, String name, String description, Map<String, String> permissions) {
        Role role = new Role(code, name, description, true);
        role.permissions.putAll(permissions);
        return role;
    }

    /** A role an administrator made. The grants are checked against the catalog by the caller. */
    public static Role custom(String code, String name, String description, Map<String, String> grants) {
        Role role = new Role(code, name, description, false);
        role.permissions.putAll(grants);
        return role;
    }

    /** Changes a custom role; default roles follow their templates only. */
    public void edit(String newName, String newDescription, Map<String, String> grants) {
        if (systemRole) {
            throw new IllegalStateException("Default roles cannot be edited");
        }
        name = newName;
        description = newDescription;
        permissions.clear();
        permissions.putAll(grants);
    }

    /**
     * Default roles follow their template: when a newer version of MailPilot adds permissions to the
     * catalog, the default roles get them on the next start.
     *
     * @return whether anything changed
     */
    public boolean followTemplate(String templateName, String templateDescription, Map<String, String> granted) {
        if (!systemRole) {
            return false;
        }
        boolean changed = !permissions.equals(granted)
                || !name.equals(templateName)
                || !Objects.equals(description, templateDescription);
        if (changed) {
            permissions.clear();
            permissions.putAll(granted);
            name = templateName;
            description = templateDescription;
        }
        return changed;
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

    public Set<String> getPermissions() {
        return Set.copyOf(permissions.keySet());
    }

    /** Permission → scope, sorted. */
    public Map<String, String> getGrants() {
        return new TreeMap<>(permissions);
    }

    /** The scope {@code permission} is granted in, or null when the role does not hold it. */
    public String scopeOf(String permission) {
        return permissions.get(permission);
    }
}
