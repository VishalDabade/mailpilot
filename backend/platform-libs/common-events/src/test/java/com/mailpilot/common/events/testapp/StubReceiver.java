package com.mailpilot.common.events.testapp;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** A tiny HTTP server standing in for another service's /internal/events. */
final class StubReceiver implements AutoCloseable {

    record Received(Map<String, String> headers, String body) {}

    private final HttpServer server;
    final List<Received> received = new CopyOnWriteArrayList<>();
    volatile int status = 202;

    StubReceiver() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/internal/events", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(new Received(
                    Map.of(
                            "source", header(exchange, "X-MailPilot-Source"),
                            "timestamp", header(exchange, "X-MailPilot-Timestamp"),
                            "signature", header(exchange, "X-MailPilot-Signature")),
                    body));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    private static String header(com.sun.net.httpserver.HttpExchange exchange, String name) {
        String v = exchange.getRequestHeaders().getFirst(name);
        return v == null ? "" : v;
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/internal/events";
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
