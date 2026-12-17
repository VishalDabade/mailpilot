package com.mailpilot.gateway.filter;

import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Accepts a safe {@code X-Correlation-Id} from the client or creates one, forwards it to the service
 * and returns it in the response. Same format rules as common-web, so the id is identical in the
 * gateway and every service log line. A WebFilter (not a route filter) so even 404s and 429s get one.
 */
@Component
public class CorrelationIdFilter implements WebFilter, Ordered {

    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE;

    private static final Pattern SAFE = Pattern.compile("^[A-Za-z0-9-]{8,64}$");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(GatewayHeaders.CORRELATION_ID);
        String id = incoming != null && SAFE.matcher(incoming).matches()
                ? incoming
                : UUID.randomUUID().toString();
        exchange.getAttributes().put(GatewayHeaders.CORRELATION_ATTR, id);
        // Set just before the response is written: services echo the header too, and the gateway copies
        // their headers, so setting it now would end up as two values.
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(GatewayHeaders.CORRELATION_ID, id);
            return Mono.empty();
        });
        ServerHttpRequest request = exchange.getRequest()
                .mutate()
                .headers(h -> h.set(GatewayHeaders.CORRELATION_ID, id))
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    public static String of(ServerWebExchange exchange) {
        Object id = exchange.getAttribute(GatewayHeaders.CORRELATION_ATTR);
        return id == null ? null : id.toString();
    }
}
