package com.mailpilot.delivery.sending.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The events of sending a campaign (D-04). Received: the request from campaign-service, the email from
 * content-service and the recipients from audience-service. Published: progress, back to campaign-service.
 */
public final class SendingEvents {

    private SendingEvents() {}

    public static final String SEND_REQUESTED = "campaign.campaign.send-requested.v1";
    public static final String EMAIL_READY = "content.campaign-email.ready.v1";
    public static final String RECIPIENTS = "audience.campaign-recipients.resolved.v1";
    public static final String PROGRESSED = "delivery.campaign-send.progressed.v1";

    /** The part of the request delivery needs (the audience is campaign-service's and audience-service's). */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record SendRequested(
            UUID sendId,
            UUID campaignId,
            String name,
            UUID ownerId,
            UUID senderId,
            String fromName,
            String fromEmail,
            String replyTo,
            String subject,
            String previewText,
            Boolean trackOpens,
            Boolean trackClicks) {}

    public record EmailReady(UUID sendId, UUID campaignId, boolean found, String html) {}

    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Recipient(
            UUID contactId,
            String email,
            String firstName,
            String lastName,
            String phone,
            String company,
            String city,
            String country,
            Map<String, Object> custom,
            List<UUID> tags,
            List<UUID> lists) {}

    public record Recipients(
            UUID sendId,
            UUID campaignId,
            int batch,
            boolean last,
            int total,
            String error,
            List<Recipient> recipients) {}

    /** Pause, resume or cancel (D-06): PAUSE, RESUME or CANCEL. */
    public record Control(UUID sendId, UUID campaignId, String action, String byName) {}

    public static final String CONTROL = "campaign.campaign.send-control.v1";

    /** @param status SENDING, PAUSED, SENT, CANCELLED or FAILED */
    public record Progressed(
            UUID sendId, UUID campaignId, String status, int total, int sent, int failed, String reason) {}
}
