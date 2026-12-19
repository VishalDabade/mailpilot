package com.mailpilot.audience.campaign.application;

import com.mailpilot.audience.contact.application.ContactService;
import com.mailpilot.audience.contact.application.ContactService.Unsubscribed;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.crypto.UnsubscribeTokens.Unsubscribe;
import com.mailpilot.common.events.EventPublisher;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The unsubscribe link in each campaign email (D-04). Opening it shows a page with one button, so link
 * checkers in mail programs do not unsubscribe anyone; the one-click request mail programs send
 * ({@code List-Unsubscribe-Post}, RFC 8058) unsubscribes at once.
 */
@Service
public class UnsubscribeLinks {

    public enum Result {
        UNSUBSCRIBED,
        ALREADY,
        INVALID
    }

    /** Told to delivery-service, for campaign reports (T-03). */
    public static final String UNSUBSCRIBED = "audience.contact.unsubscribed.v1";

    public record UnsubscribedEvent(UUID contactId, UUID campaignId, Instant occurredAt) {}

    private final UnsubscribeTokens tokens;
    private final ContactService contacts;
    private final EventPublisher events;
    private final Clock clock;

    public UnsubscribeLinks(
            @Value("${mailpilot.unsubscribe.secret}") String secret,
            ContactService contacts,
            EventPublisher events,
            Clock clock) {
        this.tokens = new UnsubscribeTokens(secret);
        this.contacts = contacts;
        this.events = events;
        this.clock = clock;
    }

    /** Whether the link is genuine (before showing the button). */
    public boolean valid(String token) {
        return tokens.read(token).isPresent();
    }

    @Transactional
    public Result unsubscribe(String token) {
        Optional<Unsubscribe> u = tokens.read(token);
        if (u.isEmpty()) {
            return Result.INVALID;
        }
        Unsubscribed done =
                contacts.unsubscribeByLink(u.get().contactId(), u.get().campaignId());
        if (done == Unsubscribed.UNSUBSCRIBED && u.get().campaignId() != null) {
            events.publish(
                    UNSUBSCRIBED,
                    "contact/" + u.get().contactId(),
                    new UnsubscribedEvent(u.get().contactId(), u.get().campaignId(), Instant.now(clock)));
        }
        return switch (done) {
            case UNSUBSCRIBED -> Result.UNSUBSCRIBED;
            case ALREADY, NOT_FOUND -> Result.ALREADY;
        };
    }
}
