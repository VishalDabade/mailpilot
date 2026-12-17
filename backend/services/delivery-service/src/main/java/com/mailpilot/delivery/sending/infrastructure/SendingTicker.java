package com.mailpilot.delivery.sending.infrastructure;

import com.mailpilot.delivery.sending.application.SendingWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the sending worker: batch after batch while there is work, then a short pause. */
@Component
@ConditionalOnProperty(name = "mailpilot.delivery.sending.enabled", havingValue = "true", matchIfMissing = true)
class SendingTicker {

    private static final Logger LOG = LoggerFactory.getLogger(SendingTicker.class);
    private static final int MAX_BATCHES_PER_RUN = 20;

    private final SendingWorker worker;

    SendingTicker(SendingWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${mailpilot.delivery.sending.tick-ms:1000}", initialDelay = 10_000)
    void run() {
        try {
            for (int i = 0; i < MAX_BATCHES_PER_RUN && worker.tick() > 0; i++) {
                // keep going while there is work
            }
        } catch (RuntimeException e) {
            LOG.warn("Sending stopped for a moment", e);
        }
    }
}
