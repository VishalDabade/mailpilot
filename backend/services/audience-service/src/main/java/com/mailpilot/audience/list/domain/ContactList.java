package com.mailpilot.audience.list.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.SQLRestriction;

/**
 * A list of contacts that a person keeps by hand (or fills by import). A contact may be on many lists.
 * Deleted lists are kept for a while, then removed with their members.
 */
@Entity
@Table(name = "contact_list")
@SoftDeletable
@SQLRestriction("deleted_at is null")
public class ContactList extends AuditedEntity {

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    protected ContactList() {}

    public static ContactList create(String name, String description, String ownerName) {
        ContactList l = new ContactList();
        l.name = name;
        l.description = description;
        l.ownerName = ownerName;
        return l;
    }

    /** @return the names of the attributes that changed */
    public List<String> update(String newName, String newDescription) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(name, newName)) {
            changed.add("name");
        }
        if (!Objects.equals(description, newDescription)) {
            changed.add("description");
        }
        name = newName;
        description = newDescription;
        return changed;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getOwnerName() {
        return ownerName;
    }
}
