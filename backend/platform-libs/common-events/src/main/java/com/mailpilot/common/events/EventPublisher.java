package com.mailpilot.common.events;

import java.util.UUID;

/**
 * Records events in the transactional outbox. Must be called inside the transaction that makes the
 * change: the event is stored if, and only if, the change commits.
 */
public interface EventPublisher {

    /** Publishes an event and returns its id. */
    UUID publish(String type, String subject, Object data);
}
