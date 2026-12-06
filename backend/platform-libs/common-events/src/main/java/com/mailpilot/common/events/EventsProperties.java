package com.mailpilot.common.events;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code mailpilot.events.*}.
 *
 * @param relay outbox relay settings
 */
@ConfigurationProperties("mailpilot.events")
public record EventsProperties(Relay relay) {

    public EventsProperties {
        relay = relay == null ? new Relay(null, null, null, null, null) : relay;
    }

    /**
     * @param enabled      run the relay loop (needs an {@link EventTransport}); tests turn it off and call the relay directly
     * @param batchSize    events claimed per round
     * @param pollInterval pause between rounds when the outbox is empty
     * @param maxBackoff   longest wait before retrying a failed event
     * @param retention    how long published events are kept before they are purged
     */
    public record Relay(
            Boolean enabled, Integer batchSize, Duration pollInterval, Duration maxBackoff, Duration retention) {

        public Relay {
            enabled = enabled == null || enabled;
            batchSize = batchSize == null ? 100 : batchSize;
            pollInterval = pollInterval == null ? Duration.ofMillis(500) : pollInterval;
            maxBackoff = maxBackoff == null ? Duration.ofMinutes(5) : maxBackoff;
            retention = retention == null ? Duration.ofDays(7) : retention;
        }
    }
}
