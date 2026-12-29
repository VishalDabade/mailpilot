package com.mailpilot.common.events.testapp;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootApplication
public class EventsTestApplication {

    /** Records what it saw. */
    public static class RecordingHandler implements EventHandler {
        public record Seen(UUID eventId, String type, String payloadName) {}

        public final List<Seen> seen = new CopyOnWriteArrayList<>();

        @Override
        public String name() {
            return "recording";
        }

        @Override
        public boolean handles(String type) {
            return type.startsWith("test.thing.");
        }

        @Override
        public void handle(EventEnvelope e) {
            Payload p = e.dataAs(Payload.class);
            seen.add(new Seen(e.id(), e.type(), p.name()));
        }
    }

    /** Fails the first N times per event, then succeeds. */
    public static class FlakyHandler implements EventHandler {
        public final Map<UUID, AtomicInteger> calls = new ConcurrentHashMap<>();
        public volatile int failTimes = 0;

        @Override
        public String name() {
            return "flaky";
        }

        @Override
        public boolean handles(String type) {
            return type.equals("test.thing.flaky.v1");
        }

        @Override
        public void handle(EventEnvelope e) {
            int n = calls.computeIfAbsent(e.id(), k -> new AtomicInteger()).incrementAndGet();
            if (n <= failTimes) {
                throw new IllegalStateException("simulated failure " + n);
            }
        }
    }

    /** Writes nothing (like an HTTP push): records whether a database transaction was open while it ran. */
    public static class NoTransactionHandler implements EventHandler {
        public final List<Boolean> transactionOpen = new CopyOnWriteArrayList<>();

        @Override
        public String name() {
            return "no-transaction";
        }

        @Override
        public boolean handles(String type) {
            return type.startsWith("plain.thing.");
        }

        @Override
        public boolean transactional() {
            return false;
        }

        @Override
        public void handle(EventEnvelope e) {
            transactionOpen.add(TransactionSynchronizationManager.isActualTransactionActive());
        }
    }

    public record Payload(String name, int amount) {}

    @Bean
    RecordingHandler recordingHandler() {
        return new RecordingHandler();
    }

    @Bean
    FlakyHandler flakyHandler() {
        return new FlakyHandler();
    }

    @Bean
    NoTransactionHandler noTransactionHandler() {
        return new NoTransactionHandler();
    }
}
