package com.mailpilot.delivery.report.infrastructure;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.delivery.report.application.CampaignUnsubscribes;
import org.springframework.stereotype.Component;

/** audience-service: a contact unsubscribed with the link in a campaign email (T-03). */
@Component
class UnsubscribeHandler implements EventHandler {

    private final CampaignUnsubscribes unsubscribes;

    UnsubscribeHandler(CampaignUnsubscribes unsubscribes) {
        this.unsubscribes = unsubscribes;
    }

    @Override
    public String name() {
        return "campaign-unsubscribes";
    }

    @Override
    public boolean handles(String eventType) {
        return CampaignUnsubscribes.UNSUBSCRIBED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        unsubscribes.record(event.dataAs(CampaignUnsubscribes.Unsubscribed.class));
    }
}
