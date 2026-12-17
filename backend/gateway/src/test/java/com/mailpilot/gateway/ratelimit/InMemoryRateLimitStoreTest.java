package com.mailpilot.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class InMemoryRateLimitStoreTest {

    private final AtomicLong now =
            new AtomicLong(Instant.parse("2026-11-28T10:00:00Z").toEpochMilli());
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now.get());
        }
    };

    private final InMemoryRateLimitStore store = new InMemoryRateLimitStore(3, Duration.ofSeconds(60), clock);

    @Test
    void allowsUpToLimitThenBlocksUntilNextWindow() {
        assertThat(store.consume("ip:1").block().remaining()).isEqualTo(2);
        assertThat(store.consume("ip:1").block().allowed()).isTrue();
        assertThat(store.consume("ip:1").block().allowed()).isTrue();

        RateLimitStore.Decision blocked = store.consume("ip:1").block();
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isEqualTo(60);

        now.addAndGet(Duration.ofSeconds(45).toMillis());
        assertThat(store.consume("ip:1").block().retryAfterSeconds()).isEqualTo(15);

        now.addAndGet(Duration.ofSeconds(15).toMillis());
        assertThat(store.consume("ip:1").block().allowed()).as("new window").isTrue();
    }

    @Test
    void callersAreCountedSeparately() {
        for (int i = 0; i < 3; i++) {
            store.consume("user:a").block();
        }

        assertThat(store.consume("user:a").block().allowed()).isFalse();
        assertThat(store.consume("user:b").block().allowed()).isTrue();
    }
}
