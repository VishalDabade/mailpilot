package com.mailpilot.campaign.campaign.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the campaign API returns (never entities). */
public final class CampaignViews {

    private CampaignViews() {}

    /** Who it goes to (audience-service ids). */
    public record AudienceView(
            List<UUID> lists,
            List<UUID> groups,
            List<UUID> segments,
            List<UUID> excludeLists,
            List<UUID> excludeGroups,
            List<UUID> excludeSegments) {}

    /** The five sections; each is done when it has what sending needs. */
    public record Checklist(boolean to, boolean from, boolean subject, boolean sendTime, boolean content) {

        public int done() {
            return (to ? 1 : 0) + (from ? 1 : 0) + (subject ? 1 : 0) + (sendTime ? 1 : 0) + (content ? 1 : 0);
        }
    }

    /**
     * A campaign.
     *
     * @param recipientsEstimate the count when the recipients were saved; counted again when sending
     * @param contentId its own email in content-service
     * @param done how many of the five sections are done
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record CampaignView(
            UUID id,
            String name,
            String description,
            String type,
            String status,
            boolean archived,
            AudienceView recipients,
            Integer recipientsEstimate,
            String recipientsSummary,
            UUID senderId,
            String fromName,
            String fromEmail,
            String replyTo,
            String subject,
            String previewText,
            Tracking tracking,
            String sendMode,
            Instant scheduledAt,
            String timeZone,
            UUID contentId,
            UUID ownerId,
            String ownerName,
            String updatedByName,
            Instant createdAt,
            Instant updatedAt,
            Checklist checklist,
            int done,
            long version,
            Sending sending) {}

    /**
     * Sending (D-04): null until Send is pressed.
     *
     * @param total recipients found when sending started
     */
    public record Sending(
            Instant requestedAt,
            Instant startedAt,
            Instant finishedAt,
            Integer total,
            Integer sent,
            Integer failed,
            String failureReason) {}

    /** Open and click tracking (T-02); a null part stays as it is. */
    public record Tracking(Boolean opens, Boolean clicks) {}

    /** The sections to change; a null section stays as it is. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Changes(
            Setup setup,
            Recipients recipients,
            From from,
            Subject subject,
            SendTime sendTime,
            Content content,
            Tracking tracking) {}

    public record Setup(String name, String description) {}

    public record Recipients(AudienceView audience, Integer estimate, String summary) {}

    public record From(UUID senderId, String name, String email, String replyTo) {}

    public record Subject(String subject, String previewText) {}

    /** {@code mode} NOW or SCHEDULED; a scheduled time in a time zone such as Asia/Kolkata. */
    public record SendTime(String mode, Instant scheduledAt, String timeZone) {}

    /** {@code contentId} null takes the email away. */
    public record Content(UUID contentId) {}
}
