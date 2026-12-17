package com.mailpilot.audience.exporting.infrastructure;

import com.mailpilot.audience.exporting.application.ExportRunner;
import com.mailpilot.audience.exporting.application.ExportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Writes large exports in the background: every few seconds it takes the oldest waiting export. On
 * start-up, exports cut off by a restart are queued again (they start over). Every hour, files kept 7
 * days are removed.
 */
@Component
@ConditionalOnProperty(name = "mailpilot.audience.export-worker-enabled", havingValue = "true", matchIfMissing = true)
class ExportWorker {

    private static final Logger log = LoggerFactory.getLogger(ExportWorker.class);

    private final ExportRunner runner;
    private final ExportService exports;

    ExportWorker(ExportRunner runner, ExportService exports) {
        this.runner = runner;
        this.exports = exports;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        int n = runner.resumeInterrupted();
        if (n > 0) {
            log.info("Starting {} export(s) again after a restart", n);
        }
    }

    @Scheduled(fixedDelayString = "${mailpilot.audience.export-poll-ms:5000}", initialDelay = 10_000)
    void poll() {
        while (runner.runNext()) {
            // the next waiting export, if any
        }
    }

    @Scheduled(cron = "${mailpilot.audience.export-cleanup-cron:0 15 * * * *}")
    void removeExpired() {
        int n = exports.removeExpired();
        if (n > 0) {
            log.info("Removed {} export file(s) kept for 7 days", n);
        }
    }
}
