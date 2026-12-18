package com.mailpilot.delivery.tracking.application;

import java.time.Instant;
import java.util.UUID;

/** Published (T-02): a person opened a campaign email or clicked one of its links, for the contact's timeline. */
public final class TrackingEvents {

    private TrackingEvents() {}

    public static final String ENGAGED = "delivery.contact.engaged.v1";

    /**
     * @param kind OPEN (the first time) or CLICK (the first time on that link)
     * @param url the address clicked; null for an open
     */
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
}
