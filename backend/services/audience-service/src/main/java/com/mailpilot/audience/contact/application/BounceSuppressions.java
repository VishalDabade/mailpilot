package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.contact.domain.SuppressionReason.Source;
import com.mailpilot.common.audit.actor.ActorContext;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Addresses delivery-service found bouncing or complaining (T-01) go on the suppression list: a hard bounce
 * as HARD_BOUNCE (its contact becomes BOUNCED), a complaint as COMPLAINT (COMPLAINED). An address already on
 * the list keeps its reason.
 */
@Service
public class BounceSuppressions {

    public static final String SUPPRESS_REQUESTED = "delivery.address.suppress-requested.v1";
    static final String ACTOR_NAME = "MailPilot (bounces)";

    /** What delivery-service sends: reason HARD_BOUNCE or COMPLAINT. */
    public record SuppressRequested(String email, String reason, String note, UUID bounceId) {}

    private final Suppressions suppressions;

    public BounceSuppressions(Suppressions suppressions) {
        this.suppressions = suppressions;
    }

    @Transactional
    public void suppress(SuppressRequested r) {
        String email = Suppressions.normalize(r.email());
        if (email == null) {
            return;
        }
        SuppressionReason reason =
                "COMPLAINT".equals(r.reason()) ? SuppressionReason.COMPLAINT : SuppressionReason.HARD_BOUNCE;
        Source source = reason == SuppressionReason.COMPLAINT ? Source.COMPLAINT : Source.BOUNCE;
        try (ActorContext.Scope ignored = ActorContext.bind(ActorContext.SYSTEM, ACTOR_NAME)) {
            suppressions.add(List.of(email), reason, source, r.note());
        }
    }
}
