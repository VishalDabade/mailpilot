package com.mailpilot.audience.suppression.infrastructure;

import com.mailpilot.audience.suppression.application.SuppressionImportRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reads queued suppression imports in the background; after a restart, cut-off ones are read again. */
@Component
@ConditionalOnProperty(
        name = "mailpilot.audience.suppression-worker-enabled",
        havingValue = "true",
        matchIfMissing = true)
class SuppressionImportWorker {

    private static final Logger log = LoggerFactory.getLogger(SuppressionImportWorker.class);

    private final SuppressionImportRunner runner;

    SuppressionImportWorker(SuppressionImportRunner runner) {
        this.runner = runner;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        int n = runner.resumeInterrupted();
        if (n > 0) {
            log.info("Reading {} suppression import(s) again after a restart", n);
        }
    }

    @Scheduled(fixedDelayString = "${mailpilot.audience.suppression-poll-ms:3000}", initialDelay = 10_000)
    void poll() {
        while (runner.runNext()) {
            // the next waiting import, if any
        }
    }
}
