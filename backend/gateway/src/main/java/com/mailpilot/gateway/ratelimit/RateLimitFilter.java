package com.mailpilot.gateway.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.gateway.error.GatewayErrors;
import com.mailpilot.gateway.filter.GatewayHeaders;
import java.net.InetSocketAddress;
import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Limits API requests per caller: the user id once login exists (forwarded identity), otherwise the
 * client address. Returns {@code 429 RATE_LIMITED} in the standard envelope with {@code Retry-After}.
 * Actuator and CORS preflight requests are not counted. Public pages anyone can call (sign-in help, unsubscribe)
 * have a second, stricter limit per address on top.
 */
public class RateLimitFilter implements WebFilter, Ordered {

    public static final String LIMIT_HEADER = "X-RateLimit-Limit";
    public static final String REMAINING_HEADER = "X-RateLimit-Remaining";

    private final RateLimitStore store;
    private final RateLimitStore strict;
    private final List<String> strictPaths;
    private final ObjectMapper mapper;

    public RateLimitFilter(RateLimitStore store, ObjectMapper mapper) {
        this(store, null, List.of(), mapper);
    }

    public RateLimitFilter(RateLimitStore store, RateLimitStore strict, List<String> strictPaths, ObjectMapper mapper) {
        this.store = store;
        this.strict = strict;
        this.strictPaths = List.copyOf(strictPaths);
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!exchange.getRequest().getPath().value().startsWith("/api/")
                || exchange.getRequest().getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }
        String path = exchange.getRequest().getPath().value();
        if (strict != null && strictPaths.stream().anyMatch(path::startsWith)) {
            return strict.consume("strict:" + addressKey(exchange))
                    .flatMap(decision -> decision.allowed() ? limit(exchange, chain) : refuse(exchange, decision));
        }
        return limit(exchange, chain);
    }

    private Mono<Void> limit(ServerWebExchange exchange, WebFilterChain chain) {
        return store.consume(callerKey(exchange)).flatMap(decision -> {
            HttpHeaders headers = exchange.getResponse().getHeaders();
            headers.set(LIMIT_HEADER, String.valueOf(decision.limit()));
            headers.set(REMAINING_HEADER, String.valueOf(decision.remaining()));
            if (decision.allowed()) {
                return chain.filter(exchange);
            }
            return refuse(exchange, decision);
        });
    }

    private Mono<Void> refuse(ServerWebExchange exchange, RateLimitStore.Decision decision) {
        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.set(LIMIT_HEADER, String.valueOf(decision.limit()));
        headers.set(REMAINING_HEADER, String.valueOf(decision.remaining()));
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
        return GatewayErrors.write(
                exchange,
                mapper,
                HttpStatus.TOO_MANY_REQUESTS,
                "RATE_LIMITED",
                "Too many requests. Retry after " + decision.retryAfterSeconds() + " seconds.");
    }

    /**
     * Runs after the security chain, so X-User-Id is the validated token subject (client values were
     * stripped before); anonymous public calls are counted per IP.
     */
    static String callerKey(ServerWebExchange exchange) {
        String user = exchange.getRequest().getHeaders().getFirst(GatewayHeaders.USER_ID);
        if (user != null && !user.isBlank()) {
            return "user:" + user;
        }
        return addressKey(exchange);
    }

    static String addressKey(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return "ip:"
                + (remote == null || remote.getAddress() == null
                        ? "unknown"
                        : remote.getAddress().getHostAddress());
    }

    /** After Spring Security's WebFilterChainProxy (order -100), so limits apply per authenticated user. */
    public static final int ORDER = -50;

    @Override
    public int getOrder() {
        return ORDER;
    }
}
