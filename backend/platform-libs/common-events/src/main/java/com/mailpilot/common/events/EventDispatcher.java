package com.mailpilot.common.events;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Delivers an incoming event to every {@link DomainEventHandler} that wants its type, each once
 * (dedupe per handler name). The broker listener (common-messaging) calls this; tests call it directly.
 * A handler failure propagates so the broker retries the event; handlers that already succeeded are
 * skipped on the retry.
 */
public class EventDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EventDispatcher.class);

    private final List<DomainEventHandler> handlers;
    private final IdempotentConsumer consumer;

    public EventDispatcher(List<DomainEventHandler> handlers, IdempotentConsumer consumer) {
        this.handlers = List.copyOf(handlers);
        this.consumer = consumer;
        long distinct =
                handlers.stream().map(DomainEventHandler::name).distinct().count();
        if (distinct != handlers.size()) {
            throw new IllegalStateException(
                    "Two event handlers share a name; names are dedupe keys and must be unique");
        }
    }

    /** Event types this service consumes (queue bindings). */
    public Set<String> eventTypes() {
        Set<String> types = new TreeSet<>();
        handlers.forEach(h -> types.addAll(h.eventTypes()));
        return types;
    }

    /** Returns the number of handlers that ran (0 when all had already processed the event). */
    public int dispatch(EventEnvelope event) {
        int ran = 0;
        for (DomainEventHandler handler : handlers) {
            if (handler.eventTypes().contains(event.type())) {
                if (consumer.handleOnce(handler.name(), event, handler::handle)) {
                    ran++;
                } else {
                    log.debug("Event {} already processed by {}", event.eventId(), handler.name());
                }
            }
        }
        return ran;
    }
}
