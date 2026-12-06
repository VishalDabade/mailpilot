package com.mailpilot.audit.log.api;

import com.mailpilot.audit.log.application.AuditLog;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Inbound from every service: an auditable action happened (common-audit {@code AuditRecorder}). */
@Component
public class AuditEventHandler implements DomainEventHandler {

    static final String AUDITABLE_ACTION_PERFORMED = "AuditableActionPerformed";

    private final AuditLog auditLog;

    public AuditEventHandler(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    @Override
    public String name() {
        return "audit.store";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(AUDITABLE_ACTION_PERFORMED);
    }

    @Override
    public void handle(EventEnvelope event) {
        auditLog.store(event);
    }
}
