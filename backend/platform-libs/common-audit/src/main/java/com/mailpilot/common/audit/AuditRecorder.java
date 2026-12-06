package com.mailpilot.common.audit;

import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.MailPilotAuthentication;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Records an auditable action as an {@code AuditableActionPerformed} event in the caller's
 * transaction; audit-service stores it in the append-only {@code audit_event} table. Tenant, actor and
 * trace id come from the context (outbox envelope); actor type, IP and user agent from the request.
 */
public class AuditRecorder {

    public static final String EVENT_TYPE = "AuditableActionPerformed";
    private static final Pattern ACTION = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*){1,4}");

    private final OutboxEventPublisher events;

    public AuditRecorder(OutboxEventPublisher events) {
        this.events = events;
    }

    /**
     * @param action     {@code <area>.<entity>.<verb>}, e.g. {@code identity.user.invited}
     * @param entityType e.g. {@code User}
     * @param changes    changed fields (before/after or new values); masked before storing
     */
    public void record(String action, String entityType, UUID entityId, Map<String, ?> changes) {
        if (action == null || !ACTION.matcher(action).matches()) {
            throw new IllegalArgumentException("Audit action must look like area.entity.verb: " + action);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        payload.put("entityType", entityType);
        payload.put("entityId", entityId);
        payload.put("actorType", actorType());
        payload.put("actorName", actorName());
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servlet) {
            payload.put("ip", servlet.getRequest().getRemoteAddr());
            String agent = servlet.getRequest().getHeader("User-Agent");
            payload.put("userAgent", agent == null ? null : agent.substring(0, Math.min(agent.length(), 300)));
        }
        payload.put("changes", AuditMasking.mask(changes));
        events.publish(EVENT_TYPE, 1, entityType, entityId, payload);
    }

    /** The name at the time of the action, so the log still reads correctly after a rename. */
    private static String actorName() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof MailPilotAuthentication mp) {
            return mp.getPrincipal().name();
        }
        return null;
    }

    private static String actorType() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof MailPilotAuthentication mp) {
            return mp.getPrincipal().userType().name();
        }
        return "SYSTEM";
    }
}
