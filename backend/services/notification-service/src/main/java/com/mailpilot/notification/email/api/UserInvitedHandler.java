package com.mailpilot.notification.email.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.notification.email.application.PlatformEmailService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound from identity-service: email the invitation link to a new team member. */
@Component
public class UserInvitedHandler implements DomainEventHandler {

    public static final String TYPE = "UserInvited";

    private final PlatformEmailService emails;

    public UserInvitedHandler(PlatformEmailService emails) {
        this.emails = emails;
    }

    @Override
    public String name() {
        return "notification.invitation-email";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(TYPE);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode p = event.payload();
        String inviter = EventFields.text(p, "inviterName", null);
        emails.queue(
                "invite",
                EventFields.required(p, "email", TYPE),
                inviter == null || inviter.isBlank()
                        ? "You're invited to MailPilot"
                        : inviter + " invited you to MailPilot",
                Map.of(
                        "name", EventFields.text(p, "name", "there"),
                        "inviterName", inviter == null || inviter.isBlank() ? "Your administrator" : inviter,
                        "acceptUrl", EventFields.link(p, "acceptUrl", TYPE),
                        "expiresAt", EventFields.text(p, "expiresAt", "")),
                event.tenantId(),
                event.eventId());
    }
}
