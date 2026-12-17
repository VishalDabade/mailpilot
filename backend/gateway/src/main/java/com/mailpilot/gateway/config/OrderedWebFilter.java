package com.mailpilot.gateway.config;

import org.springframework.core.Ordered;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** A lambda WebFilter with an explicit order. */
final class OrderedWebFilter implements WebFilter, Ordered {

    private final int order;
    private final WebFilter delegate;

    OrderedWebFilter(int order, WebFilter delegate) {
        this.order = order;
        this.delegate = delegate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return delegate.filter(exchange, chain);
    }

    @Override
    public int getOrder() {
        return order;
    }
}
