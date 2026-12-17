package com.mailpilot.content.template.application;

import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.content.template.domain.EmailTemplateRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands a campaign's email to delivery-service when the campaign is sent (D-04), as it is at that moment:
 * later edits do not change what goes out.
 */
@Service
public class CampaignEmails {

    public static final String SEND_REQUESTED = "campaign.campaign.send-requested.v1";
    public static final String READY = "content.campaign-email.ready.v1";

    /** The part of the send request this service needs. */
    public record SendRequested(UUID sendId, UUID campaignId, UUID contentId) {}

    /** The email to send; {@code found} false when it no longer exists (the send then fails). */
    public record Ready(UUID sendId, UUID campaignId, boolean found, String html) {}

    private final EmailTemplateRepository templates;
    private final EventPublisher events;

    public CampaignEmails(EmailTemplateRepository templates, EventPublisher events) {
        this.templates = templates;
        this.events = events;
    }

    @Transactional
    public void handOver(SendRequested r) {
        String html = r.contentId() == null
                ? null
                : templates.findById(r.contentId()).map(t -> t.getHtml()).orElse(null);
        events.publish(READY, "campaign/" + r.campaignId(), new Ready(r.sendId(), r.campaignId(), html != null, html));
    }
}
