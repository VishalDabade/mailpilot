package com.mailpilot.campaign.campaign.application;

import java.util.List;
import java.util.UUID;

/**
 * The events of sending a campaign (D-04). This service publishes {@link #SEND_REQUESTED} (to audience,
 * content and delivery) and receives {@link #PROGRESSED} from delivery-service.
 */
public final class SendEvents {

    private SendEvents() {}

    public static final String SEND_REQUESTED = "campaign.campaign.send-requested.v1";
    public static final String PROGRESSED = "delivery.campaign-send.progressed.v1";
    public static final String CONTROL = "campaign.campaign.send-control.v1";

    /**
     * Pause, resume or cancel a send (D-06).
     *
     * @param action PAUSE, RESUME or CANCEL
     */
    public record Control(UUID sendId, UUID campaignId, String action, String byName) {}

    /** Who the campaign goes to (audience-service ids). */
    public record Audience(
            List<UUID> lists,
            List<UUID> groups,
            List<UUID> segments,
            List<UUID> excludeLists,
            List<UUID> excludeGroups,
            List<UUID> excludeSegments) {}

    /**
     * Everything a send needs, as it was when Send was pressed. {@code ownContactsOf}: the person who sent it
     * may see only their own contacts (OWN scope), so only those receive; null for all.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record SendRequested(
            UUID sendId,
            UUID campaignId,
            String name,
            UUID ownerId,
            UUID contentId,
            UUID senderId,
            String fromName,
            String fromEmail,
            String replyTo,
            String subject,
            String previewText,
            Audience audience,
            UUID ownContactsOf,
            boolean trackOpens,
            boolean trackClicks) {}

    /**
     * How far a send is.
     *
     * @param status SENDING, SENT or FAILED
     */
    public record Progressed(
            UUID sendId, UUID campaignId, String status, int total, int sent, int failed, String reason) {}
}
