package com.mailpilot.gateway;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Minimal backend service that records the headers it receives. */
final class FakeDownstream implements AutoCloseable {

    private final HttpServer server;
    private volatile Map<String, List<String>> lastHeaders = Map.of();
    private final AtomicInteger hits = new AtomicInteger();

    FakeDownstream() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            Map<String, List<String>> copy = new ConcurrentHashMap<>();
            exchange.getRequestHeaders().forEach((k, v) -> copy.put(k.toLowerCase(), List.copyOf(v)));
            lastHeaders = copy;
            hits.incrementAndGet();
            byte[] body = "{\"data\":{\"ok\":true}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    String header(String name) {
        List<String> values = lastHeaders.get(name.toLowerCase());
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    int hits() {
        return hits.get();
    }

    void reset() {
        lastHeaders = Map.of();
        hits.set(0);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
