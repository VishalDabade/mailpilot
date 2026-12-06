package com.mailpilot.common.events;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Background loop around {@link OutboxRelay}: keeps going while there is work, sleeps for the poll
 * interval when the outbox is empty, and purges old published events once an hour.
 */
public class OutboxRelayRunner implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayRunner.class);
    private static final Duration PURGE_EVERY = Duration.ofHours(1);

    private final OutboxRelay relay;
    private final EventsProperties.Relay settings;
    private volatile ScheduledExecutorService executor;
    private volatile Instant nextPurge = Instant.now().plus(PURGE_EVERY);

    public OutboxRelayRunner(OutboxRelay relay, EventsProperties.Relay settings) {
        this.relay = relay;
        this.settings = settings;
    }

    @Override
    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("outbox-relay").daemon().factory());
        executor.schedule(this::round, 0, TimeUnit.MILLISECONDS);
        log.info("Outbox relay started (batch {}, poll {})", settings.batchSize(), settings.pollInterval());
    }

    private void round() {
        long delay = settings.pollInterval().toMillis();
        try {
            int sent = relay.publishPending();
            if (sent >= settings.batchSize()) {
                delay = 0;
            }
            if (Instant.now().isAfter(nextPurge)) {
                nextPurge = Instant.now().plus(PURGE_EVERY);
                relay.purgePublished();
            }
        } catch (RuntimeException e) {
            log.warn("Outbox relay round failed; retrying: {}", e.toString());
            delay = Math.max(delay, 5_000);
        }
        ScheduledExecutorService current = executor;
        if (current != null && !current.isShutdown()) {
            current.schedule(this::round, delay, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService current = executor;
        executor = null;
        if (current != null) {
            current.shutdown();
            try {
                current.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return executor != null;
    }
}
