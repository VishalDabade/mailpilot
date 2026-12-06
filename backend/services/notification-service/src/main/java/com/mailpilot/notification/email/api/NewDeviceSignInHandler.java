package com.mailpilot.notification.email.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.notification.email.application.PlatformEmailService;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound from identity-service: security notice for a sign-in from an unfamiliar browser and network. */
@Component
public class NewDeviceSignInHandler implements DomainEventHandler {

    public static final String TYPE = "NewDeviceSignIn";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    private final PlatformEmailService emails;

    public NewDeviceSignInHandler(PlatformEmailService emails) {
        this.emails = emails;
    }

    @Override
    public String name() {
        return "notification.new-device-sign-in-email";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(TYPE);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode p = event.payload();
        emails.queue(
                "new-sign-in",
                EventFields.required(p, "email", TYPE),
                "New sign-in to your MailPilot account",
                Map.<String, Object>of(
                        "name", EventFields.text(p, "name", "there"),
                        "device", EventFields.text(p, "device", "Unknown device"),
                        "ip", EventFields.text(p, "ip", "unknown"),
                        "when", when(EventFields.text(p, "signedInAt", "")),
                        "sessionsUrl", EventFields.link(p, "sessionsUrl", TYPE)),
                event.tenantId(),
                event.eventId());
    }

    private static String when(String instant) {
        try {
            return WHEN.format(Instant.parse(instant));
        } catch (DateTimeParseException e) {
            return "just now";
        }
    }
}
