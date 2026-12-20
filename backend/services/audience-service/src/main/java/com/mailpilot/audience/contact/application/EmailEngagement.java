package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.domain.ContactRepository;
import com.mailpilot.audience.engagement.application.EngagementLog;
import com.mailpilot.common.audit.actor.ActorContext;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens, clicks and replies to campaign emails (T-02, T-01), on the contact's timeline: the first open of each
 * email, the first click on each of its links and each reply, as delivery-service reports them. They are also
 * kept for engagement conditions in segments (T-04); a reply counts as an open.
 */
@Service
public class EmailEngagement {

    public static final String ENGAGED = "delivery.contact.engaged.v1";
    static final String OPENED = "EMAIL_OPENED";
    static final String CLICKED = "EMAIL_CLICKED";
    static final String REPLIED = "EMAIL_REPLIED";

    /** What delivery-service sends: kind OPEN, CLICK or REPLY; url for a click; subject for a reply. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Engaged(
            UUID contactId,
            UUID campaignId,
            String campaignName,
            UUID messageId,
            String kind,
            String url,
            String device,
            String country,
            Instant occurredAt,
            String subject) {}

    private final ActivityLog activity;
    private final ContactRepository contacts;
    private final EngagementLog engagement;

    public EmailEngagement(ActivityLog activity, ContactRepository contacts, EngagementLog engagement) {
        this.activity = activity;
        this.contacts = contacts;
        this.engagement = engagement;
    }

    @Transactional
    public void record(Engaged e) {
        if (e.contactId() == null || !contacts.existsById(e.contactId())) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        if (e.campaignId() != null) {
            details.put("campaignId", e.campaignId().toString());
        }
        if (e.campaignName() != null) {
            details.put("campaignName", e.campaignName());
        }
        if (e.url() != null) {
            details.put("url", e.url());
        }
        if (e.device() != null && !"Unknown".equals(e.device())) {
            details.put("device", e.device());
        }
        if (e.country() != null) {
            details.put("country", e.country());
        }
        if (e.subject() != null) {
            details.put("subject", e.subject().length() > 300 ? e.subject().substring(0, 300) : e.subject());
        }
        boolean click = "CLICK".equals(e.kind());
        boolean reply = "REPLY".equals(e.kind());
        String type = click ? CLICKED : reply ? REPLIED : OPENED;
        Instant at = e.occurredAt() == null ? Instant.now() : e.occurredAt();
        engagement.engaged(e.contactId(), e.campaignId(), e.campaignName(), click, e.url(), at);
        try (ActorContext.Scope ignored = ActorContext.bind(ActorContext.SYSTEM, "MailPilot")) {
            activity.record(SubjectType.CONTACT, e.contactId(), type, at, details);
        }
    }
}
