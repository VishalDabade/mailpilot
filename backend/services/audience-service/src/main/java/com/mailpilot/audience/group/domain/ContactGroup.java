package com.mailpilot.audience.group.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.SQLRestriction;

/**
 * A group of contacts with a category, colour and status, used to choose who receives a campaign. A
 * contact may be in many groups. Deleted groups are kept for a while, then removed with their members.
 */
@Entity
@Table(name = "contact_group")
@SoftDeletable
@SQLRestriction("deleted_at is null")
public class ContactGroup extends AuditedEntity {

    /** What a person sets. */
    public record Settings(String name, String description, String category, String color, GroupStatus status) {}

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(length = 60)
    private String category;

    @Column(nullable = false, length = 20)
    private String color;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private GroupStatus status;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    protected ContactGroup() {}

    public static ContactGroup create(Settings s, String ownerName) {
        ContactGroup g = new ContactGroup();
        g.apply(s);
        g.ownerName = ownerName;
        return g;
    }

    /** @return the names of the settings that changed */
    public List<String> update(Settings s) {
        List<String> changed = new ArrayList<>();
        note(changed, "name", name, s.name());
        note(changed, "description", description, s.description());
        note(changed, "category", category, s.category());
        note(changed, "color", color, s.color());
        note(changed, "status", status, s.status());
        apply(s);
        return changed;
    }

    public Settings settings() {
        return new Settings(name, description, category, color, status);
    }

    private void apply(Settings s) {
        name = s.name();
        description = s.description();
        category = s.category();
        color = s.color();
        status = s.status();
    }

    private static void note(List<String> changed, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changed.add(field);
        }
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public String getColor() {
        return color;
    }

    public GroupStatus getStatus() {
        return status;
    }

    public String getOwnerName() {
        return ownerName;
    }
}
