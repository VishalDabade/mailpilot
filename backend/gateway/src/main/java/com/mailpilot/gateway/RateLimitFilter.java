package com.mailpilot.gateway;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Fixed-window rate limit per user (or per client IP for anonymous calls). In memory, like the
 * reference locally; production uses the Redis-backed limiter (plan 9.4).
 */
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

    private record Window(long start, AtomicInteger count) {}

    private final GatewayProperties.RateLimit limit;
    private final GatewayErrors errors;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired
    public RateLimitFilter(GatewayProperties props, GatewayErrors errors) {
        this(props, errors, Clock.systemUTC());
    }

    RateLimitFilter(GatewayProperties props, GatewayErrors errors, Clock clock) {
        this.limit = props.rateLimit();
        this.errors = errors;
        this.clock = clock;
    }

    @Override
    public int getOrder() {
        return -50;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return exchange.getPrincipal()
                .map(p -> p instanceof Authentication a ? "u:" + a.getName() : "u:" + p.getName())
                .defaultIfEmpty(ipKey(exchange))
                .flatMap(key -> allow(exchange, key) ? chain.filter(exchange) : reject(exchange));
    }

    private boolean allow(ServerWebExchange exchange, String key) {
        long now = clock.millis();
        long windowMillis = limit.windowSeconds() * 1000L;
        Window window = windows.compute(
                key, (k, w) -> w == null || now - w.start() >= windowMillis ? new Window(now, new AtomicInteger()) : w);
        int used = window.count().incrementAndGet();
        int remaining = Math.max(0, limit.requests() - used);
        long resetSeconds = Math.max(1, (window.start() + windowMillis - now + 999) / 1000);
        var headers = exchange.getResponse().getHeaders();
        headers.set("RateLimit-Limit", String.valueOf(limit.requests()));
        headers.set("RateLimit-Remaining", String.valueOf(remaining));
        headers.set("RateLimit-Reset", String.valueOf(resetSeconds));
        if (used > limit.requests()) {
            headers.set("Retry-After", String.valueOf(resetSeconds));
            return false;
        }
        return true;
    }

    private Mono<Void> reject(ServerWebExchange exchange) {
        return errors.write(
                exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests. Try again later.");
    }

    private static String ipKey(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return "ip:" + (remote == null ? "unknown" : remote.getAddress().getHostAddress());
    }
}
