package com.mailpilot.gateway.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import reactor.core.publisher.Mono;

/**
 * Fixed-window counter in this JVM. Correct for one gateway instance (local development); with
 * several instances each would allow the full limit; MailPilot runs a single gateway.
 */
public class InMemoryRateLimitStore implements RateLimitStore {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int limit;
    private final long windowMillis;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public InMemoryRateLimitStore(int limit, Duration window, Clock clock) {
        this.limit = limit;
        this.windowMillis = window.toMillis();
        this.clock = clock;
    }

    @Override
    public Mono<Decision> consume(String key) {
        long now = clock.millis();
        long windowStart = now - (now % windowMillis);
        Window w = windows.compute(
                key,
                (k, existing) -> existing == null || existing.start != windowStart
                        ? new Window(windowStart, 1)
                        : existing.increment());
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(old -> old.start < windowStart);
        }
        long retryAfter = Math.max(1, (windowStart + windowMillis - now + 999) / 1000);
        boolean allowed = w.count <= limit;
        return Mono.just(new Decision(allowed, limit, Math.max(0, limit - w.count), retryAfter));
    }

    private record Window(long start, int count) {
        Window increment() {
            return new Window(start, count + 1);
        }
    }
}
