package com.mailpilot.delivery.bounce.infrastructure;

import com.mailpilot.delivery.bounce.application.BounceMailboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reads the bounce mailboxes every few minutes (T-01). */
@Component
@ConditionalOnProperty(name = "mailpilot.delivery.bounces.enabled", havingValue = "true", matchIfMissing = true)
class BouncePoller {

    private static final Logger LOG = LoggerFactory.getLogger(BouncePoller.class);

    private final BounceMailboxService mailboxes;

    BouncePoller(BounceMailboxService mailboxes) {
        this.mailboxes = mailboxes;
    }

    @Scheduled(fixedDelayString = "${mailpilot.delivery.bounces.read-every-ms:300000}", initialDelay = 60_000)
    void run() {
        try {
            int found = mailboxes.readAll();
            if (found > 0) {
                LOG.info("{} bounces or complaints found in the bounce mailboxes", found);
            }
        } catch (RuntimeException e) {
            LOG.warn("Reading the bounce mailboxes stopped for now", e);
        }
    }
}
