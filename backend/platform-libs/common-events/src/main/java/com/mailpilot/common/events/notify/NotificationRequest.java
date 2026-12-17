package com.mailpilot.common.events.notify;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * "Please tell these people": sent by any service, delivered by platform-service's notification
 * centre (F-06), which applies each person's preferences, writes the text and sends the email.
 *
 * @param kind a code from platform-service's notification catalog, e.g. {@code security.account_locked}
 * @param recipients who to tell; the email address is needed for the email channel
 * @param params values for the kind's texts; a value ending in {@code Z} that parses as an instant is
 *     shown in the recipient's own time zone and formats
 * @param link where the notification leads in the app, e.g. {@code /team/users/0193…}; null for none
 */
public record NotificationRequest(String kind, List<Recipient> recipients, Map<String, String> params, String link) {

    /** The event type the request travels as (outbox, then signed HTTP to platform-service). */
    public static final String EVENT_TYPE = "notification.user.requested.v1";

    public NotificationRequest {
        if (kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("A notification needs a kind");
        }
        recipients = recipients == null ? List.of() : List.copyOf(recipients);
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    public record Recipient(UUID userId, String email, String name) {}
}
