package com.mailpilot.common.events.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Background thread that keeps calling {@link OutboxDispatcher#dispatchOnce()}: immediately again
 * while there is work, after {@code poll-interval} when the outbox is empty. Purges old delivered
 * events once an hour. Own thread, so services do not need {@code @EnableScheduling}.
 */
public class OutboxWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
    private static final Duration PURGE_EVERY = Duration.ofHours(1);

    private final OutboxDispatcher dispatcher;
    private final OutboxProperties props;
    private final Clock clock;
    private ScheduledExecutorService executor;
    private volatile boolean running;
    private Instant lastPurge = Instant.EPOCH;

    public OutboxWorker(OutboxDispatcher dispatcher, OutboxProperties props, Clock clock) {
        this.dispatcher = dispatcher;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "mailpilot-outbox");
            t.setDaemon(true);
            return t;
        });
        running = true;
        executor.schedule(this::loop, 0, TimeUnit.MILLISECONDS);
        log.info("Outbox worker started (poll every {})", props.pollInterval());
    }

    private void loop() {
        if (!running) {
            return;
        }
        long delay = props.pollInterval().toMillis();
        try {
            if (dispatcher.dispatchOnce() > 0) {
                delay = 0;
            }
            Instant now = Instant.now(clock);
            if (Duration.between(lastPurge, now).compareTo(PURGE_EVERY) > 0) {
                lastPurge = now;
                int purged = dispatcher.purgeDelivered();
                if (purged > 0) {
                    log.info("Purged {} delivered outbox events", purged);
                }
            }
        } catch (RuntimeException e) {
            log.error("Outbox poll failed; retrying in {}", props.pollInterval(), e);
        }
        if (running) {
            executor.schedule(this::loop, delay, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void stop() {
        running = false;
        if (executor != null) {
            executor.shutdown();
            try {
                executor.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Stop before the DataSource closes. */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 1000;
    }
}
