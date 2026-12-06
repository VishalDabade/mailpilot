package com.mailpilot.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class RateLimitFilterTest {

    private final GatewayProperties props =
            new GatewayProperties(List.of(), new GatewayProperties.RateLimit(2, 60), null, null);

    @Test
    void rejectsCallsOverTheLimitWithRetryAfter() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        RateLimitFilter filter = new RateLimitFilter(props, new GatewayErrors(new ObjectMapper()), clock);
        AtomicInteger passed = new AtomicInteger();

        MockServerWebExchange last = null;
        for (int i = 0; i < 3; i++) {
            last = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/x")
                    .remoteAddress(new java.net.InetSocketAddress("10.0.0.1", 1234)));
            filter.filter(last, ex -> {
                        passed.incrementAndGet();
                        return Mono.empty();
                    })
                    .block();
        }

        assertThat(passed).hasValue(2);
        assertThat(last.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(last.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("60");
        assertThat(last.getResponse().getHeaders().getFirst("RateLimit-Remaining"))
                .isEqualTo("0");
    }
}
