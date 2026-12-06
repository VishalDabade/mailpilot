package com.mailpilot.notification.email.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.notification.email.application.PlatformEmailService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound from identity-service: security notice when two-step sign-in was turned off or reset. */
@Component
public class MfaDisabledHandler implements DomainEventHandler {

    public static final String TYPE = "MfaDisabled";

    private final PlatformEmailService emails;

    public MfaDisabledHandler(PlatformEmailService emails) {
        this.emails = emails;
    }

    @Override
    public String name() {
        return "notification.mfa-disabled-email";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(TYPE);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode p = event.payload();
        boolean byAdmin = "ADMIN".equals(EventFields.text(p, "by", "SELF"));
        emails.queue(
                "mfa-disabled",
                EventFields.required(p, "email", TYPE),
                byAdmin ? "Your two-step sign-in was reset" : "Two-step sign-in was turned off",
                Map.<String, Object>of("name", EventFields.text(p, "name", "there"), "byAdmin", byAdmin),
                event.tenantId(),
                event.eventId());
    }
}
