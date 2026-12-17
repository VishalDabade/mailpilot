package com.mailpilot.content.template.infrastructure;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.content.template.application.CampaignEmails;
import org.springframework.stereotype.Component;

/** A campaign was sent: hand its email to delivery-service. */
@Component
class CampaignEmailHandler implements EventHandler {

    private final CampaignEmails emails;

    CampaignEmailHandler(CampaignEmails emails) {
        this.emails = emails;
    }

    @Override
    public String name() {
        return "campaign-email-hand-over";
    }

    @Override
    public boolean handles(String eventType) {
        return CampaignEmails.SEND_REQUESTED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        emails.handOver(event.dataAs(CampaignEmails.SendRequested.class));
    }
}
