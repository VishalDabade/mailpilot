package com.mailpilot.platform.usage.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.platform.PlatformEvents;
import com.mailpilot.platform.usage.application.UsageService;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound: a service reports the current total of a stock metric it owns (users, contacts…). */
@Component
public class UsageReportedHandler implements DomainEventHandler {

    private final UsageService usage;

    public UsageReportedHandler(UsageService usage) {
        this.usage = usage;
    }

    @Override
    public String name() {
        return "platform.record-usage";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(PlatformEvents.USAGE_REPORTED);
    }

    @Override
    public void handle(EventEnvelope event) {
        if (event.tenantId() == null) {
            throw new IllegalArgumentException("UsageReported must carry the company");
        }
        JsonNode p = event.payload();
        usage.reported(p.path("metric").asText(null), p.path("value").asLong());
    }
}
