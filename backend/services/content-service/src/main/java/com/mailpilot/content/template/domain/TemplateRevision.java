package com.mailpilot.content.template.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** An earlier version of a template's content. Never changed; the oldest are removed past 30. */
@Entity
@Table(name = "email_template_revision")
public class TemplateRevision {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id = UuidV7.generate();

    @Column(name = "template_id", nullable = false, updatable = false)
    private UUID templateId;

    @Column(nullable = false, updatable = false)
    private int number;

    @Column(columnDefinition = "text", updatable = false)
    private String project;

    @Column(columnDefinition = "text", updatable = false)
    private String mjml;

    @Column(nullable = false, columnDefinition = "text", updatable = false)
    private String html;

    @Column(name = "html_bytes", nullable = false, updatable = false)
    private int htmlBytes;

    @Column(name = "saved_at", nullable = false, updatable = false)
    private Instant savedAt;

    @Column(name = "saved_by", nullable = false, updatable = false)
    private UUID savedBy;

    @Column(name = "saved_by_name", nullable = false, length = 200, updatable = false)
    private String savedByName;

    protected TemplateRevision() {}

    public static TemplateRevision of(EmailTemplate t, int number, Instant at, UUID by, String byName) {
        TemplateRevision r = new TemplateRevision();
        r.templateId = t.getId();
        r.number = number;
        r.project = t.getProject();
        r.mjml = t.getMjml();
        r.html = t.getHtml();
        r.htmlBytes = t.getHtmlBytes();
        r.savedAt = at;
        r.savedBy = by;
        r.savedByName = byName;
        return r;
    }

    public EmailTemplate.Content content() {
        return new EmailTemplate.Content(project, mjml, html);
    }

    public UUID getId() {
        return id;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public int getNumber() {
        return number;
    }

    public int getHtmlBytes() {
        return htmlBytes;
    }

    public Instant getSavedAt() {
        return savedAt;
    }

    public String getSavedByName() {
        return savedByName;
    }
}
