package com.mailpilot.platform.notification.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the notification APIs return (never entities). */
public final class NotificationViews {

    private NotificationViews() {}

    public record NotificationView(
            UUID id,
            String kind,
            String category,
            String title,
            String body,
            String link,
            Instant createdAt,
            Instant readAt) {}

    /**
     * @param nextBefore pass as {@code before} for the next page; null on the last page
     */
    public record NotificationPage(List<NotificationView> items, UUID nextBefore, long unreadCount) {}

    /**
     * @param emailAvailable false when the email about it comes from elsewhere
     * @param locked a security notice: cannot be switched off
     */
    public record PreferenceView(
            String kind,
            String category,
            String label,
            String description,
            boolean inApp,
            boolean email,
            boolean emailAvailable,
            boolean locked) {}

    public record PreferenceChoice(String kind, boolean inApp, boolean email) {}

    /** An email ready for the mail server. */
    public record OutgoingEmail(UUID id, String to, String toName, String subject, String body, String link) {}
}
