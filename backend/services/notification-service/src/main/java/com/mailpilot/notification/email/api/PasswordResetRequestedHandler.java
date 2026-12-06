package com.mailpilot.notification.email.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.notification.email.application.PlatformEmailService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound from identity-service: email the password reset link. */
@Component
public class PasswordResetRequestedHandler implements DomainEventHandler {

    public static final String TYPE = "PasswordResetRequested";

    private final PlatformEmailService emails;

    public PasswordResetRequestedHandler(PlatformEmailService emails) {
        this.emails = emails;
    }

    @Override
    public String name() {
        return "notification.password-reset-email";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(TYPE);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode p = event.payload();
        emails.queue(
                "reset-password",
                EventFields.required(p, "email", TYPE),
                "Reset your MailPilot password",
                Map.of(
                        "name", EventFields.text(p, "name", "there"),
                        "resetUrl", EventFields.link(p, "resetUrl", TYPE)),
                event.tenantId(),
                event.eventId());
    }
}
