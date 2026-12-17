package com.mailpilot.gateway.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.gateway.filter.CorrelationIdFilter;
import io.netty.channel.ConnectTimeoutException;
import java.net.ConnectException;
import java.util.concurrent.TimeoutException;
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
 * Every error the gateway produces itself (no route, service down, timeout) in the standard envelope.
 * Errors returned by services pass through untouched; they already use the envelope.
 */
@Component
@Order(-2) // before Spring Boot's DefaultErrorWebExceptionHandler (-1)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    private final ObjectMapper mapper;

    public GatewayErrorHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        String path = exchange.getRequest().getPath().value();
        if (isServiceUnreachable(ex)) {
            log.warn(
                    "Service unreachable for {} [traceId={}]: {}",
                    path,
                    CorrelationIdFilter.of(exchange),
                    ex.toString());
            return GatewayErrors.write(
                    exchange,
                    mapper,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "SERVICE_UNAVAILABLE",
                    "The service is temporarily unavailable. Please retry.");
        }
        if (isTimeout(ex)) {
            log.warn("Service timeout for {} [traceId={}]", path, CorrelationIdFilter.of(exchange));
            return GatewayErrors.write(
                    exchange,
                    mapper,
                    HttpStatus.GATEWAY_TIMEOUT,
                    "SERVICE_TIMEOUT",
                    "The service did not respond in time.");
        }
        if (ex instanceof ResponseStatusException rse) {
            HttpStatusCode code = rse.getStatusCode();
            HttpStatus status = HttpStatus.resolve(code.value());
            if (status == HttpStatus.NOT_FOUND) {
                return GatewayErrors.write(exchange, mapper, status, "NOT_FOUND", "Resource not found");
            }
            if (status != null && status.is4xxClientError()) {
                return GatewayErrors.write(exchange, mapper, status, status.name(), status.getReasonPhrase());
            }
            if (status == HttpStatus.SERVICE_UNAVAILABLE || status == HttpStatus.BAD_GATEWAY) {
                return GatewayErrors.write(
                        exchange,
                        mapper,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "SERVICE_UNAVAILABLE",
                        "The service is temporarily unavailable. Please retry.");
            }
            if (status == HttpStatus.GATEWAY_TIMEOUT) {
                return GatewayErrors.write(
                        exchange, mapper, status, "SERVICE_TIMEOUT", "The service did not respond in time.");
            }
        }
        log.error("Gateway error for {} [traceId={}]", path, CorrelationIdFilter.of(exchange), ex);
        return GatewayErrors.write(
                exchange,
                mapper,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Something went wrong. Quote the traceId when reporting it.");
    }

    private static boolean isServiceUnreachable(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof ConnectTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTimeout(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof TimeoutException) {
                return true;
            }
        }
        return false;
    }
}
