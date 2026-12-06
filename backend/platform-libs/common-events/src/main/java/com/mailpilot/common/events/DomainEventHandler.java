package com.mailpilot.common.events;

import java.util.Set;

/**
 * Reacts to domain events from other services. Each handler is called at most once per event
 * ({@link IdempotentConsumer}), inside a transaction, with the event's tenant bound.
 */
public interface DomainEventHandler {

    /** Stable consumer name for dedupe, e.g. {@code identity.tenant-provisioned}. Never rename. */
    String name();

    /** Event types this handler wants. */
    Set<String> eventTypes();

    void handle(EventEnvelope event);
}
