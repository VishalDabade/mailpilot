package com.mailpilot.common.events;

/**
 * Reacts to events from this service's outbox. Each handler runs in its own transaction and at most
 * once per event (tracked in the service's {@code <prefix>_processed_event} table by {@link #name()}).
 * Throwing makes the event retry later with backoff.
 *
 * <pre>
 * &#64;Component
 * class StartWelcomeJourney implements EventHandler {
 *     public String name() { return "start-welcome-journey"; }
 *     public boolean handles(String type) { return type.equals("audience.contact.created.v1"); }
 *     public void handle(EventEnvelope e) { var created = e.dataAs(ContactCreated.class); ... }
 * }
 * </pre>
 */
public interface EventHandler {

    /** Stable, unique id. Renaming it makes the handler process old events again. */
    String name();

    boolean handles(String eventType);

    void handle(EventEnvelope event) throws Exception;

    /**
     * Whether {@link #handle} runs in a database transaction (the default). A handler that only calls out
     * (another service over HTTP) and writes nothing returns false: the call is then made without holding a
     * database connection, and the "done" mark is written once it succeeded.
     */
    default boolean transactional() {
        return true;
    }
}
