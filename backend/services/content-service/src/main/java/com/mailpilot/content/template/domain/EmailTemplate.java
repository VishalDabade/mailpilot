package com.mailpilot.content.template.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * A saved email template. Builder templates keep the builder's project data and the MJML it made, plus the
 * HTML that is sent; code templates keep only their HTML. Deleted for good.
 *
 * <p>Category and sharing are set when it is made; later changes go through the repository's own updates,
 * so they never change the version the editor saves with.
 */
@Entity
@Table(name = "email_template")
public class EmailTemplate extends AuditedEntity {

    /** What the editor saved. */
    public record Content(String project, String mjml, String html) {}

    @Column(nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private TemplateEditor editor;

    @NotAudited
    @Column(columnDefinition = "text")
    private String project;

    @NotAudited
    @Column(columnDefinition = "text")
    private String mjml;

    @NotAudited
    @Column(nullable = false, columnDefinition = "text")
    private String html = "";

    @NotAudited
    @Column(name = "html_bytes", nullable = false)
    private int htmlBytes;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    @NotAudited
    @Column(name = "updated_by_name", nullable = false, length = 200)
    private String updatedByName;

    @NotAudited
    @Column(name = "category_id", updatable = false)
    private UUID categoryId;

    /**
     * false (the default for new templates): only the person who made it, and those whose view permission
     * reaches every record, see it. true: shared with the team, read-only for others with OWN-scoped editing.
     */
    @NotAudited
    @Column(nullable = false, updatable = false)
    private boolean shared = false;

    /** A campaign's own email (D-03): kept out of the template list. Null for templates. */
    @NotAudited
    @Column(name = "campaign_id", updatable = false)
    private UUID campaignId;

    protected EmailTemplate() {}

    public static EmailTemplate create(
            String name, TemplateEditor editor, Content content, String actorName, UUID categoryId) {
        EmailTemplate t = new EmailTemplate();
        t.name = name;
        t.categoryId = categoryId;
        t.editor = editor;
        t.ownerName = actorName;
        t.updatedByName = actorName;
        t.replace(content, actorName);
        return t;
    }

    public void rename(String newName, String actorName) {
        name = newName;
        updatedByName = actorName;
    }

    /** New content; a code template never takes builder data. */
    public void replace(Content c, String actorName) {
        project = editor == TemplateEditor.BUILDER ? c.project() : null;
        mjml = editor == TemplateEditor.BUILDER ? c.mjml() : null;
        html = c.html() == null ? "" : c.html();
        htmlBytes = html.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        updatedByName = actorName;
    }

    public Content content() {
        return new Content(project, mjml, html);
    }

    public String getName() {
        return name;
    }

    public TemplateEditor getEditor() {
        return editor;
    }

    public String getProject() {
        return project;
    }

    public String getMjml() {
        return mjml;
    }

    public String getHtml() {
        return html;
    }

    public int getHtmlBytes() {
        return htmlBytes;
    }

    public String getOwnerName() {
        return ownerName;
    }

    /** Before it is saved: this email belongs to a campaign. */
    public void belongTo(UUID campaign) {
        campaignId = campaign;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public boolean isShared() {
        return shared;
    }

    public String getUpdatedByName() {
        return updatedByName;
    }
}
