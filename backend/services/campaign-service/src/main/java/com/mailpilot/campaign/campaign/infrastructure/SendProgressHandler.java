package com.mailpilot.campaign.campaign.infrastructure;

import com.mailpilot.campaign.campaign.application.CampaignService;
import com.mailpilot.campaign.campaign.application.SendEvents;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import org.springframework.stereotype.Component;

/** Keeps a campaign's status and counts in step with what delivery-service reports while sending. */
@Component
class SendProgressHandler implements EventHandler {

    private final CampaignService campaigns;

    SendProgressHandler(CampaignService campaigns) {
        this.campaigns = campaigns;
    }

    @Override
    public String name() {
        return "campaign-send-progress";
    }

    @Override
    public boolean handles(String eventType) {
        return SendEvents.PROGRESSED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        campaigns.progress(event.dataAs(SendEvents.Progressed.class));
    }
}
