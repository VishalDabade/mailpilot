package com.mailpilot.audience.contact.infrastructure;

import com.mailpilot.audience.contact.application.BounceSuppressions;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import org.springframework.stereotype.Component;

/** delivery-service found an address bouncing or complaining: it gets no more email (T-01). */
@Component
class BounceSuppressionHandler implements EventHandler {

    private final BounceSuppressions suppressions;

    BounceSuppressionHandler(BounceSuppressions suppressions) {
        this.suppressions = suppressions;
    }

    @Override
    public String name() {
        return "bounce-suppressions";
    }

    @Override
    public boolean handles(String eventType) {
        return BounceSuppressions.SUPPRESS_REQUESTED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        suppressions.suppress(event.dataAs(BounceSuppressions.SuppressRequested.class));
    }
}
