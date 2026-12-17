package com.mailpilot.common.events.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.events.*}
 *
 * @param source name stamped on published events (defaults to spring.application.name)
 * @param dispatcherEnabled run the background delivery worker (tests switch it off and call it directly)
 * @param pollInterval pause between polls when the previous poll found nothing
 * @param batchSize events claimed per poll
 * @param lease how long a claimed batch stays reserved; an expired lease means the worker died
 * @param maxAttempts after this many failures an event becomes DEAD (dead letter)
 * @param initialBackoff delay after the first failure, doubled on each further failure
 * @param maxBackoff upper bound for the delay
 * @param retention delivered events older than this are deleted (DEAD ones are kept)
 */
@ConfigurationProperties("mailpilot.events")
public record OutboxProperties(
        String source,
        @DefaultValue("true") boolean dispatcherEnabled,
        @DefaultValue("1s") Duration pollInterval,
        @DefaultValue("50") int batchSize,
        @DefaultValue("5m") Duration lease,
        @DefaultValue("10") int maxAttempts,
        @DefaultValue("5s") Duration initialBackoff,
        @DefaultValue("1h") Duration maxBackoff,
        @DefaultValue("30d") Duration retention) {

    /** Delay before attempt {@code attempts + 1}. */
    public Duration backoffAfter(int attempts) {
        long factor = 1L << Math.min(Math.max(attempts - 1, 0), 20);
        Duration delay = initialBackoff.multipliedBy(factor);
        return delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
    }
}
