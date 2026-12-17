package com.mailpilot.audience.campaign.application;

import com.mailpilot.audience.contact.application.ContactService;
import com.mailpilot.audience.contact.application.ContactService.Unsubscribed;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.crypto.UnsubscribeTokens.Unsubscribe;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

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

    private final UnsubscribeTokens tokens;
    private final ContactService contacts;

    public UnsubscribeLinks(@Value("${mailpilot.unsubscribe.secret}") String secret, ContactService contacts) {
        this.tokens = new UnsubscribeTokens(secret);
        this.contacts = contacts;
    }

    /** Whether the link is genuine (before showing the button). */
    public boolean valid(String token) {
        return tokens.read(token).isPresent();
    }

    public Result unsubscribe(String token) {
        Optional<Unsubscribe> u = tokens.read(token);
        if (u.isEmpty()) {
            return Result.INVALID;
        }
        Unsubscribed done =
                contacts.unsubscribeByLink(u.get().contactId(), u.get().campaignId());
        return switch (done) {
            case UNSUBSCRIBED -> Result.UNSUBSCRIBED;
            case ALREADY, NOT_FOUND -> Result.ALREADY;
        };
    }
}
