package com.mailpilot.common.events.notify;

import com.mailpilot.common.events.EventPublisher;
import java.util.List;
import java.util.Map;

/**
 * Asks the notification centre to tell people something. Written to the outbox in the caller's
 * transaction: a rolled-back change never notifies anyone, a committed one always does.
 */
public class Notifier {

    private final EventPublisher events;

    public Notifier(EventPublisher events) {
        this.events = events;
    }

    public void notify(NotificationRequest request) {
        if (request.recipients().isEmpty()) {
            return;
        }
        events.publish(NotificationRequest.EVENT_TYPE, "notification/" + request.kind(), request);
    }

    public void notify(String kind, NotificationRequest.Recipient to, Map<String, String> params, String link) {
        notify(new NotificationRequest(kind, List.of(to), params, link));
    }
}
