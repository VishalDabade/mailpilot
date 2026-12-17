package com.mailpilot.audience.importing.infrastructure;

import com.mailpilot.audience.importing.application.ImportRunner;
import com.mailpilot.audience.importing.application.ImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs imports in the background: every few seconds it takes the oldest waiting import and runs it to
 * the end. On start-up, imports cut off by a restart are queued again and carry on from their last saved
 * batch (one audience-service instance is assumed). Each night, uploads never started are removed.
 */
@Component
@ConditionalOnProperty(name = "mailpilot.audience.import-worker-enabled", havingValue = "true", matchIfMissing = true)
class ImportWorker {

    private static final Logger log = LoggerFactory.getLogger(ImportWorker.class);

    private final ImportRunner runner;
    private final ImportService imports;

    ImportWorker(ImportRunner runner, ImportService imports) {
        this.runner = runner;
        this.imports = imports;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        int n = runner.resumeInterrupted();
        if (n > 0) {
            log.info("Carrying on with {} import(s) cut off by a restart", n);
        }
    }

    @Scheduled(fixedDelayString = "${mailpilot.audience.import-poll-ms:5000}", initialDelay = 10_000)
    void poll() {
        while (runner.runNext()) {
            // the next waiting import, if any
        }
    }

    @Scheduled(cron = "${mailpilot.audience.import-cleanup-cron:0 50 3 * * *}")
    void cleanUp() {
        int n = imports.removeAbandoned();
        if (n > 0) {
            log.info("Removed {} upload(s) that were never imported", n);
        }
    }
}
