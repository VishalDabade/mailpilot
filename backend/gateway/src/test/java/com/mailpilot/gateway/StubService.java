package com.mailpilot.gateway;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * A tiny downstream service for gateway tests: answers every request with JSON naming itself and
 * remembers the headers of the last request it received.
 */
final class StubService implements AutoCloseable {

    private final DisposableServer server;
    private final Map<String, String> lastHeaders = new ConcurrentHashMap<>();
    private volatile String lastPath;

    StubService(String name) {
        server = HttpServer.create()
                .host("127.0.0.1")
                .port(0)
                .handle((req, res) -> {
                    lastHeaders.clear();
                    req.requestHeaders().forEach(e -> lastHeaders.put(e.getKey().toLowerCase(), e.getValue()));
                    lastPath = req.uri();
                    String body = "{\"data\":{\"service\":\"" + name + "\"}}";
                    // Like common-web, echo the correlation id and set a security header itself.
                    String correlation = req.requestHeaders().get("X-Correlation-Id");
                    if (correlation != null) {
                        res.header("X-Correlation-Id", correlation);
                    }
                    return res.header("Content-Type", "application/json")
                            .header("X-Frame-Options", "SAMEORIGIN")
                            .sendString(Mono.just(body), StandardCharsets.UTF_8);
                })
                .bindNow();
    }

    String url() {
        return "http://127.0.0.1:" + server.port();
    }

    String lastHeader(String name) {
        return lastHeaders.get(name.toLowerCase());
    }

    String lastPath() {
        return lastPath;
    }

    @Override
    public void close() {
        server.disposeNow();
    }
}
