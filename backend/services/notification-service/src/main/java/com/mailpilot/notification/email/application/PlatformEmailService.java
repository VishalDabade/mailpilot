package com.mailpilot.notification.email.application;

import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Queues a rendered platform email; {@link PlatformEmailSender} delivers it. */
@Service
public class PlatformEmailService {

    private final EmailRenderer renderer;
    private final JdbcClient jdbc;
    private final Clock clock;

    public PlatformEmailService(EmailRenderer renderer, JdbcClient jdbc, Clock clock) {
        this.renderer = renderer;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Joins the event handler's transaction, so the email exists exactly when the event is marked processed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID queue(
            String template, String recipient, String subject, Map<String, Object> model, UUID tenantId, UUID eventId) {
        EmailRenderer.Rendered body = renderer.render(template, model);
        UUID id = UuidV7.next();
        Instant now = clock.instant();
        jdbc.sql(
                        """
                INSERT INTO platform_email (id, tenant_id, template, recipient, subject, body_text, body_html, status,
                                            attempts, next_attempt_at, source_event_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(id),
                        tenantId == null ? null : UuidBytes.toBytes(tenantId),
                        template,
                        recipient,
                        subject,
                        body.text(),
                        body.html(),
                        Timestamp.from(now),
                        eventId == null ? null : UuidBytes.toBytes(eventId),
                        Timestamp.from(now))
                .update();
        return id;
    }
}
