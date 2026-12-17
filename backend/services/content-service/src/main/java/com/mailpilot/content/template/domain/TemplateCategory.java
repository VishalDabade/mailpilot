package com.mailpilot.content.template.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A template category (C-03): one flat list shared by everyone. Deleted for good; its templates stay. */
@Entity
@Table(name = "template_category")
public class TemplateCategory extends AuditedEntity {

    @Column(nullable = false, length = 60)
    private String name;

    protected TemplateCategory() {}

    public static TemplateCategory create(String name) {
        TemplateCategory c = new TemplateCategory();
        c.name = name;
        return c;
    }

    public void rename(String newName) {
        name = newName;
    }

    public String getName() {
        return name;
    }
}
