package com.mailpilot.notification.email.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.notification.email.application.PlatformEmailService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound from identity-service: email the sign-up verification link. */
@Component
public class EmailVerificationRequestedHandler implements DomainEventHandler {

    public static final String TYPE = "EmailVerificationRequested";

    private final PlatformEmailService emails;

    public EmailVerificationRequestedHandler(PlatformEmailService emails) {
        this.emails = emails;
    }

    @Override
    public String name() {
        return "notification.verification-email";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(TYPE);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode p = event.payload();
        emails.queue(
                "verify-email",
                EventFields.required(p, "email", TYPE),
                "Verify your email for MailPilot",
                Map.of(
                        "name", EventFields.text(p, "name", "there"),
                        "verifyUrl", EventFields.link(p, "verifyUrl", TYPE),
                        "expiresAt", EventFields.text(p, "expiresAt", "")),
                event.tenantId(),
                event.eventId());
    }
}
