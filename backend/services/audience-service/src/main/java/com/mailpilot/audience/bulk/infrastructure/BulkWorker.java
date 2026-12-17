package com.mailpilot.audience.bulk.infrastructure;

import com.mailpilot.audience.bulk.application.BulkRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs large bulk actions in the background: every few seconds it takes the oldest waiting one. On
 * start-up, actions cut off by a restart are queued again; they carry on from their last batch.
 */
@Component
@ConditionalOnProperty(name = "mailpilot.audience.bulk-worker-enabled", havingValue = "true", matchIfMissing = true)
class BulkWorker {

    private static final Logger log = LoggerFactory.getLogger(BulkWorker.class);

    private final BulkRunner runner;

    BulkWorker(BulkRunner runner) {
        this.runner = runner;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        int n = runner.resumeInterrupted();
        if (n > 0) {
            log.info("Carrying on with {} bulk action(s) after a restart", n);
        }
    }

    @Scheduled(fixedDelayString = "${mailpilot.audience.bulk-poll-ms:3000}", initialDelay = 10_000)
    void poll() {
        while (runner.runNext()) {
            // the next waiting bulk action, if any
        }
    }
}
