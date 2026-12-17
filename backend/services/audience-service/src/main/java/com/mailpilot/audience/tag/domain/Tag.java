package com.mailpilot.audience.tag.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A free label on contacts, with a colour. Deleting one takes it off every contact. */
@Entity
@Table(name = "tag")
public class Tag extends AuditedEntity {

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, length = 20)
    private String color;

    protected Tag() {}

    public Tag(String name, String color) {
        change(name, color);
    }

    public void change(String newName, String newColor) {
        this.name = newName;
        this.color = newColor;
    }

    public String getName() {
        return name;
    }

    public String getColor() {
        return color;
    }
}
