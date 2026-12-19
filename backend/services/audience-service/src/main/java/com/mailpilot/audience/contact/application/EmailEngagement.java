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
 * Opens and clicks of campaign emails (T-02), on the contact's timeline: the first open of each email and
 * the first click on each of its links, as delivery-service reports them. They are also kept for engagement
 * conditions in segments (T-04).
 */
@Service
public class EmailEngagement {

    public static final String ENGAGED = "delivery.contact.engaged.v1";
    static final String OPENED = "EMAIL_OPENED";
    static final String CLICKED = "EMAIL_CLICKED";

    /** What delivery-service sends: kind OPEN or CLICK; url for a click. */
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
            Instant occurredAt) {}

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
        boolean click = "CLICK".equals(e.kind());
        String type = click ? CLICKED : OPENED;
        Instant at = e.occurredAt() == null ? Instant.now() : e.occurredAt();
        engagement.engaged(e.contactId(), e.campaignId(), e.campaignName(), click, e.url(), at);
        try (ActorContext.Scope ignored = ActorContext.bind(ActorContext.SYSTEM, "MailPilot")) {
            activity.record(SubjectType.CONTACT, e.contactId(), type, at, details);
        }
    }
}
