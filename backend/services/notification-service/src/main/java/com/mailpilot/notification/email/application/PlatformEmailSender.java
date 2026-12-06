package com.mailpilot.notification.email.application;

import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.notification.config.NotificationProperties;
import com.mailpilot.notification.email.domain.MailGateway;
import com.mailpilot.notification.email.domain.OutgoingEmail;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Delivers queued platform emails. Rows are claimed with {@code FOR UPDATE SKIP LOCKED} so several
 * instances can run; a failure backs off exponentially (30 s, 1 min, 2 min, ... capped at 1 h) and
 * the email is FAILED after the maximum attempts. Logs never contain full addresses or bodies.
 */
@Service
public class PlatformEmailSender {

    private static final Logger log = LoggerFactory.getLogger(PlatformEmailSender.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final MailGateway gateway;
    private final NotificationProperties.Sender settings;
    private final Clock clock;

    public PlatformEmailSender(
            JdbcClient jdbc,
            PlatformTransactionManager txManager,
            MailGateway gateway,
            NotificationProperties properties,
            Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.gateway = gateway;
        this.settings = properties.sender();
        this.clock = clock;
    }

    record Due(UUID id, String recipient, String subject, String text, String html, int attempts) {}

    @Scheduled(fixedDelayString = "${mailpilot.notification.sender.poll-interval:5s}")
    void poll() {
        if (settings.enabled()) {
            sendDue();
        }
    }

    /** Sends one batch; returns how many were sent. */
    public int sendDue() {
        Integer sent = tx.execute(status -> {
            List<Due> due = jdbc.sql(
                            """
                    SELECT id, recipient, subject, body_text, body_html, attempts FROM platform_email
                    WHERE status = 'PENDING' AND next_attempt_at <= ?
                    ORDER BY next_attempt_at LIMIT ? FOR UPDATE SKIP LOCKED""")
                    .params(Timestamp.from(clock.instant()), settings.batchSize())
                    .query((rs, i) -> new Due(
                            UuidBytes.fromBytes(rs.getBytes(1)),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getInt(6)))
                    .list();
            int ok = 0;
            for (Due email : due) {
                ok += deliver(email) ? 1 : 0;
            }
            return ok;
        });
        return sent == null ? 0 : sent;
    }

    private boolean deliver(Due email) {
        Instant now = clock.instant();
        try {
            gateway.send(new OutgoingEmail(email.recipient(), email.subject(), email.text(), email.html()));
            jdbc.sql(
                            "UPDATE platform_email SET status = 'SENT', sent_at = ?, attempts = attempts + 1, last_error = NULL WHERE id = ?")
                    .params(Timestamp.from(now), UuidBytes.toBytes(email.id()))
                    .update();
            log.info("Sent platform email {} to {}", email.id(), Hashing.maskEmail(email.recipient()));
            return true;
        } catch (Exception e) {
            int attempts = email.attempts() + 1;
            boolean giveUp = attempts >= settings.maxAttempts();
            String error = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
            jdbc.sql(
                            "UPDATE platform_email SET status = ?, attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?")
                    .params(
                            giveUp ? "FAILED" : "PENDING",
                            attempts,
                            Timestamp.from(now.plus(backoff(attempts))),
                            error.length() > 500 ? error.substring(0, 500) : error,
                            UuidBytes.toBytes(email.id()))
                    .update();
            log.warn(
                    "Platform email {} not sent (attempt {}{}): {}",
                    email.id(),
                    attempts,
                    giveUp ? ", giving up" : "",
                    e.getClass().getSimpleName());
            return false;
        }
    }

    static Duration backoff(int attempts) {
        long seconds = 30L << Math.min(attempts - 1, 7);
        return Duration.ofSeconds(Math.min(seconds, 3600));
    }
}
