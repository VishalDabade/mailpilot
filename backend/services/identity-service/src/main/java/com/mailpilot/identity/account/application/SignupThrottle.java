package com.mailpilot.identity.account.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Per-address limit on public form posts (sign-up, resend): {@value #MAX_PER_HOUR} per hour. In memory,
 * so per instance; the gateway's Redis rate limiter replaces it once Redis is available (Phase 0 item).
 */
@Component
public class SignupThrottle {

    static final int MAX_PER_HOUR = 10;
    private static final Duration WINDOW = Duration.ofHours(1);

    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public SignupThrottle(Clock clock) {
        this.clock = clock;
    }

    /** Records an attempt; false when the address is over the limit. */
    public boolean tryAcquire(String address) {
        Instant now = clock.instant();
        Deque<Instant> recent = attempts.computeIfAbsent(address == null ? "?" : address, k -> new ArrayDeque<>());
        synchronized (recent) {
            while (!recent.isEmpty() && recent.peekFirst().isBefore(now.minus(WINDOW))) {
                recent.pollFirst();
            }
            if (recent.size() >= MAX_PER_HOUR) {
                return false;
            }
            recent.addLast(now);
            return true;
        }
    }
}
