package com.mailpilot.delivery.precheck.application;

import com.mailpilot.delivery.precheck.application.PreSendViews.Group;
import com.mailpilot.delivery.precheck.application.PreSendViews.Item;
import com.mailpilot.delivery.sender.application.SendingRules;
import com.mailpilot.delivery.sending.application.SendingProperties;
import com.mailpilot.delivery.tracking.application.TrackingAddress;
import com.mailpilot.delivery.tracking.application.TrackingService;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * T-05: links MailPilot adds to every email must start at an address contacts can reach. The unsubscribe
 * link always; open and click tracking when it is switched on (else opens and clicks are never counted).
 */
@Component
public class PublicLinksCheck {

    private final SendingRules rules;
    private final TrackingService tracking;
    private final SendingProperties sending;

    public PublicLinksCheck(SendingRules rules, TrackingService tracking, SendingProperties sending) {
        this.rules = rules;
        this.tracking = tracking;
        this.sending = sending;
    }

    /** Where unsubscribe links start (UNSUBSCRIBE_BASE_URL). */
    public String unsubscribeBase() {
        return sending.unsubscribeBaseUrl().replaceAll("/+$", "");
    }

    public boolean unsubscribeReachable() {
        return TrackingAddress.isPublic(sending.unsubscribeBaseUrl());
    }

    public List<Item> check() {
        List<Item> out = new ArrayList<>();
        if (!unsubscribeReachable()) {
            out.add(Item.warn(
                    Group.LINKS,
                    "Your contacts cannot open the unsubscribe link",
                    "Unsubscribe links start at " + unsubscribeBase() + ", which your contacts cannot reach."
                            + " Set UNSUBSCRIBE_BASE_URL (or APP_URL) to a public address that passes"
                            + " /unsubscribe/ to MailPilot before sending to real contacts."));
        }
        if ((rules.trackOpens() || rules.trackClicks()) && !tracking.reachable()) {
            out.add(Item.warn(
                    Group.LINKS,
                    "Opens and clicks will not be counted",
                    "Tracking links start at " + tracking.configuredBase() + ", which your contacts cannot"
                            + " reach. Set TRACKING_BASE_URL to a public address that passes /t/ to MailPilot."
                            + " The email still arrives and its links still work."));
        }
        return out;
    }
}
