package com.mailpilot.content.template.application;

import java.time.Instant;
import java.util.UUID;

/** What the template APIs return (never entities). */
public final class TemplateViews {

    private TemplateViews() {}

    /**
     * A template in a list, without its content.
     *
     * @param categoryId null when it has none
     * @param shared false: only the person who made it (and those who may see every template) sees it
     * @param favorite the person asking starred it
     * @param campaignId the campaign whose email this is (D-03); null for templates
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record TemplateSummary(
            UUID id,
            String name,
            String editor,
            int htmlBytes,
            UUID ownerId,
            String ownerName,
            String updatedByName,
            Instant createdAt,
            Instant updatedAt,
            long version,
            UUID categoryId,
            String categoryName,
            boolean shared,
            boolean favorite,
            UUID campaignId) {}

    /** A category, with how many of the templates the person can see are in it. */
    public record CategoryView(UUID id, String name, long templates, long version) {}

    /**
     * A template with its content.
     *
     * @param project the builder's project data as JSON text; null for code templates and new builder ones
     * @param mjml the builder's MJML; null for code templates
     * @param html what is sent
     */
    public record TemplateDetail(TemplateSummary template, String project, String mjml, String html) {}

    /** After saving: the new version to send next time, and whether an earlier version was kept. */
    public record Saved(long version, Instant updatedAt, int htmlBytes, Integer revision) {}

    public record RevisionView(UUID id, int number, int htmlBytes, Instant savedAt, String savedByName) {}
}
