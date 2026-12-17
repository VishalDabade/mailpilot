package com.mailpilot.gateway.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.gateway.ratelimit.InMemoryRateLimitStore;
import com.mailpilot.gateway.ratelimit.RateLimitFilter;
import com.mailpilot.gateway.ratelimit.RateLimitStore;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;

/** CORS, security headers and rate limiting for everything entering MailPilot. */
@Configuration(proxyBeanMethods = false)
public class EdgeConfig {

    @Bean
    public Clock gatewayClock() {
        return Clock.systemUTC();
    }

    /**
     * Applied by the security chain ({@code http.cors(...)}), so even 401 responses carry CORS headers
     * and the browser app can read them.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(GatewayProperties props) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(props.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of(
                HttpHeaders.AUTHORIZATION,
                HttpHeaders.CONTENT_TYPE,
                "X-Correlation-Id",
                "Idempotency-Key",
                "If-Match"));
        cors.setExposedHeaders(List.of(
                "X-Correlation-Id",
                RateLimitFilter.LIMIT_HEADER,
                RateLimitFilter.REMAINING_HEADER,
                HttpHeaders.RETRY_AFTER));
        cors.setAllowCredentials(true);
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    /** Baseline browser protections on every response (API responses are JSON, never framed or sniffed). */
    @Bean
    public WebFilter securityHeadersFilter() {
        return new OrderedWebFilter(Ordered.HIGHEST_PRECEDENCE + 5, (exchange, chain) -> {
            boolean https =
                    "https".equalsIgnoreCase(exchange.getRequest().getURI().getScheme());
            // beforeCommit + set: overrides whatever a service sent, so each header has exactly one value
            exchange.getResponse().beforeCommit(() -> {
                HttpHeaders h = exchange.getResponse().getHeaders();
                h.set("X-Content-Type-Options", "nosniff");
                h.set("X-Frame-Options", "DENY");
                h.set("Referrer-Policy", "no-referrer");
                h.set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
                if (https) {
                    h.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
                }
                return Mono.empty();
            });
            return chain.filter(exchange);
        });
    }

    @Bean
    @ConditionalOnProperty(name = "mailpilot.gateway.rate-limit.enabled", havingValue = "true", matchIfMissing = true)
    public RateLimitFilter rateLimitFilter(GatewayProperties props, Clock clock, ObjectMapper mapper) {
        GatewayProperties.RateLimit rl = props.rateLimit();
        // In memory, per gateway instance: MailPilot runs one gateway and uses no Redis.
        RateLimitStore store = new InMemoryRateLimitStore(rl.requestsPerWindow(), rl.window(), clock);
        RateLimitStore strict = new InMemoryRateLimitStore(rl.strictRequestsPerWindow(), rl.window(), clock);
        return new RateLimitFilter(store, strict, rl.strictPaths(), mapper);
    }
}
