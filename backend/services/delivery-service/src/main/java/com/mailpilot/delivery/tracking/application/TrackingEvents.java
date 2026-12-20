package com.mailpilot.delivery.tracking.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Published (T-02): a person opened a campaign email, clicked one of its links or replied to it (T-01), for the
 * contact's timeline.
 */
public final class TrackingEvents {

    private TrackingEvents() {}

    public static final String ENGAGED = "delivery.contact.engaged.v1";

    /**
     * @param kind OPEN (the first time), CLICK (the first time on that link) or REPLY (each reply, automatic
     *     answers left out)
     * @param url the address clicked; null for an open or reply
     * @param subject a reply's subject; null otherwise
     */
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
            String subject) {

        // Checkstyle ParameterNumber: one parameter per field of this value; a builder would only add ceremony.
        @SuppressWarnings("checkstyle:ParameterNumber")
        public Engaged(
                UUID contactId,
                UUID campaignId,
                String campaignName,
                UUID messageId,
                String kind,
                String url,
                String device,
                String country,
                Instant occurredAt) {
            this(contactId, campaignId, campaignName, messageId, kind, url, device, country, occurredAt, null);
        }
    }
}
