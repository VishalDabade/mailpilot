package com.mailpilot.content.template.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;

/**
 * A reusable section: one row of an email (MJML), saved to add to other emails. Emails take a copy, so
 * changing or deleting it never changes them. Deleted for good.
 */
@Entity
@Table(name = "email_section")
public class EmailSection extends AuditedEntity {

    @Column(nullable = false, length = 200)
    private String name;

    @NotAudited
    @Column(nullable = false, columnDefinition = "text")
    private String mjml;

    @NotAudited
    @Column(name = "mjml_bytes", nullable = false)
    private int mjmlBytes;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    protected EmailSection() {}

    public static EmailSection create(String name, String mjml, String ownerName) {
        EmailSection s = new EmailSection();
        s.name = name;
        s.mjml = mjml;
        s.mjmlBytes = mjml.getBytes(StandardCharsets.UTF_8).length;
        s.ownerName = ownerName;
        return s;
    }

    public void rename(String newName) {
        name = newName;
    }

    public String getName() {
        return name;
    }

    public String getMjml() {
        return mjml;
    }

    public int getMjmlBytes() {
        return mjmlBytes;
    }

    public String getOwnerName() {
        return ownerName;
    }
}
