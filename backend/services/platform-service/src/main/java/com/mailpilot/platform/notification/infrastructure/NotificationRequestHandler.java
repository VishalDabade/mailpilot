package com.mailpilot.platform.notification.infrastructure;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.common.events.notify.NotificationRequest;
import com.mailpilot.platform.notification.application.NotificationService;
import org.springframework.stereotype.Component;

/**
 * Delivers notification requests: this service's own, and those other services push to
 * {@code /internal/events}. A failure retries with backoff; the same request is delivered once.
 */
@Component
class NotificationRequestHandler implements EventHandler {

    private final NotificationService notifications;

    NotificationRequestHandler(NotificationService notifications) {
        this.notifications = notifications;
    }

    @Override
    public String name() {
        return "notification-centre";
    }

    @Override
    public boolean handles(String eventType) {
        return NotificationRequest.EVENT_TYPE.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        notifications.deliver(event.id(), event.dataAs(NotificationRequest.class));
    }
}
