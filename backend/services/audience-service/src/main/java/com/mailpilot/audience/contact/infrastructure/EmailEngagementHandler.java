package com.mailpilot.audience.contact.infrastructure;

import com.mailpilot.audience.contact.application.EmailEngagement;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import org.springframework.stereotype.Component;

/** delivery-service saw a contact open a campaign email or click a link in it (T-02). */
@Component
class EmailEngagementHandler implements EventHandler {

    private final EmailEngagement engagement;

    EmailEngagementHandler(EmailEngagement engagement) {
        this.engagement = engagement;
    }

    @Override
    public String name() {
        return "email-engagement";
    }

    @Override
    public boolean handles(String eventType) {
        return EmailEngagement.ENGAGED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        engagement.record(event.dataAs(EmailEngagement.Engaged.class));
    }
}
