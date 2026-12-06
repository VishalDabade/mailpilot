package com.mailpilot.gateway;

import java.net.ConnectException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Reference {@code GatewayErrorHandler}: every error leaving the gateway uses the standard envelope;
 * no stack traces or internal messages are returned.
 */
@Component
@Order(-2)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    private final GatewayErrors errors;

    public GatewayErrorHandler(GatewayErrors errors) {
        this.errors = errors;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (ex instanceof ResponseStatusException rse) {
            HttpStatusCode code = rse.getStatusCode();
            HttpStatus status = HttpStatus.resolve(code.value());
            if (status == HttpStatus.NOT_FOUND) {
                return errors.write(exchange, status, "NOT_FOUND", "Not found.");
            }
            if (status == HttpStatus.SERVICE_UNAVAILABLE || status == HttpStatus.GATEWAY_TIMEOUT) {
                return unavailable(exchange, ex);
            }
            if (status != null && status.is4xxClientError()) {
                return errors.write(exchange, status, "BAD_REQUEST", "The request could not be processed.");
            }
        }
        if (hasCause(ex, ConnectException.class)) {
            return unavailable(exchange, ex);
        }
        log.error(
                "Gateway error on {} {}",
                exchange.getRequest().getMethod(),
                exchange.getRequest().getPath(),
                ex);
        return errors.write(
                exchange,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Something went wrong. Quote the trace id when contacting support.");
    }

    private Mono<Void> unavailable(ServerWebExchange exchange, Throwable ex) {
        log.warn("Upstream unavailable for {}: {}", exchange.getRequest().getPath(), ex.toString());
        return errors.write(
                exchange,
                HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICE_UNAVAILABLE",
                "The service is temporarily unavailable. Try again shortly.");
    }

    private static boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
