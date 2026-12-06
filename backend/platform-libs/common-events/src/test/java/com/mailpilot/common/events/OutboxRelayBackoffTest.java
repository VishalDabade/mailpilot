package com.mailpilot.common.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class OutboxRelayBackoffTest {

    @Test
    void backoffDoublesUpToTheLimit() {
        EventsProperties.Relay settings = new EventsProperties.Relay(null, null, null, Duration.ofMinutes(5), null);
        OutboxRelay relay = new OutboxRelay(null, null, e -> {}, null, Clock.systemUTC(), settings);
        assertThat(relay.backoff(1)).isEqualTo(Duration.ofSeconds(2));
        assertThat(relay.backoff(4)).isEqualTo(Duration.ofSeconds(16));
        assertThat(relay.backoff(9)).isEqualTo(Duration.ofMinutes(5));
        assertThat(relay.backoff(500)).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void defaultsAreSafe() {
        EventsProperties.Relay relay = new EventsProperties(null).relay();
        assertThat(relay.enabled()).isTrue();
        assertThat(relay.batchSize()).isEqualTo(100);
        assertThat(relay.pollInterval()).isEqualTo(Duration.ofMillis(500));
        assertThat(relay.retention()).isEqualTo(Duration.ofDays(7));
    }
}
