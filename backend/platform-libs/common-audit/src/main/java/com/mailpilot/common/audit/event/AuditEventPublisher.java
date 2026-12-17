package com.mailpilot.common.audit.event;

/**
 * Receives audit events inside the transaction that made the change. Implementations decide when
 * and where they go: the default logs after commit; the outbox publisher (S2-05) writes them in the
 * same transaction so they are never lost or sent for rolled-back changes.
 */
@FunctionalInterface
public interface AuditEventPublisher {

    void publish(AuditEvent event);
}
