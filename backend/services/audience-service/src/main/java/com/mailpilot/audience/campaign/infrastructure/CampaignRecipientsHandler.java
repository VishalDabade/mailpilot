package com.mailpilot.audience.campaign.infrastructure;

import com.mailpilot.audience.campaign.application.CampaignRecipients;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import org.springframework.stereotype.Component;

/** A campaign was sent: work out who receives it and hand them to delivery-service. */
@Component
class CampaignRecipientsHandler implements EventHandler {

    private final CampaignRecipients recipients;

    CampaignRecipientsHandler(CampaignRecipients recipients) {
        this.recipients = recipients;
    }

    @Override
    public String name() {
        return "campaign-recipients";
    }

    @Override
    public boolean handles(String eventType) {
        return CampaignRecipients.SEND_REQUESTED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        recipients.resolve(event.dataAs(CampaignRecipients.SendRequested.class));
    }
}
