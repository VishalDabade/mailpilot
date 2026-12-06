package com.mailpilot.common.events;

/**
 * Delivers an outbox event to the message broker. Must return only once the broker has accepted the
 * event (publisher confirm); throwing leaves the event in the outbox for a later retry.
 */
@FunctionalInterface
public interface EventTransport {

    void send(EventEnvelope envelope) throws Exception;
}
