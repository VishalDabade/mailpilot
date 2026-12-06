package com.mailpilot.common.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.web.UuidBytes;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves committed outbox events to the broker. Each round claims a batch with
 * {@code FOR UPDATE SKIP LOCKED}, so several service instances can relay in parallel without sending
 * the same event twice at the same time. Delivery is at-least-once: consumers dedupe on the event id.
 * A failed event is retried with exponential backoff and never blocks the others.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final EventTransport transport;
    private final ObjectMapper json;
    private final Clock clock;
    private final EventsProperties.Relay settings;

    public OutboxRelay(
            JdbcClient jdbc,
            TransactionTemplate tx,
            EventTransport transport,
            ObjectMapper json,
            Clock clock,
            EventsProperties.Relay settings) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.transport = transport;
        this.json = json;
        this.clock = clock;
        this.settings = settings;
    }

    private record Pending(EventEnvelope envelope, int attempts) {}

    /** Runs one round. Returns the number of events the broker accepted. */
    public int publishPending() {
        Integer sent = tx.execute(status -> {
            Instant now = clock.instant();
            List<Pending> batch = jdbc.sql(
                            """
                    SELECT id, event_type, event_version, aggregate_type, aggregate_id, tenant_id, workspace_id,
                           actor_id, trace_id, payload, occurred_at, attempts
                    FROM outbox_event
                    WHERE published_at IS NULL AND next_attempt_at <= ?
                    ORDER BY next_attempt_at, id
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED""")
                    .params(Timestamp.from(now), settings.batchSize())
                    .query((rs, row) -> read(rs))
                    .list();
            int ok = 0;
            for (Pending p : batch) {
                ok += deliver(p, now) ? 1 : 0;
            }
            return ok;
        });
        return sent == null ? 0 : sent;
    }

    /** Deletes published events older than the retention period. Returns the number deleted. */
    public int purgePublished() {
        Instant cutoff = clock.instant().minus(settings.retention());
        return jdbc.sql("DELETE FROM outbox_event WHERE published_at IS NOT NULL AND published_at < ? LIMIT 5000")
                .param(Timestamp.from(cutoff))
                .update();
    }

    private boolean deliver(Pending p, Instant now) {
        byte[] id = UuidBytes.toBytes(p.envelope().eventId());
        try {
            transport.send(p.envelope());
            jdbc.sql(
                            "UPDATE outbox_event SET published_at = ?, attempts = attempts + 1, last_error = NULL WHERE id = ?")
                    .params(Timestamp.from(clock.instant()), id)
                    .update();
            return true;
        } catch (Exception e) {
            int attempts = p.attempts() + 1;
            Instant retryAt = now.plus(backoff(attempts));
            String error = abbreviate(e.getClass().getSimpleName() + ": " + e.getMessage());
            jdbc.sql("UPDATE outbox_event SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?")
                    .params(attempts, Timestamp.from(retryAt), error, id)
                    .update();
            if (attempts >= 10) {
                log.error(
                        "Outbox event {} ({}) still not delivered after {} attempts: {}",
                        p.envelope().eventId(),
                        p.envelope().type(),
                        attempts,
                        error);
            } else {
                log.warn(
                        "Outbox event {} ({}) not delivered, attempt {}, retry at {}: {}",
                        p.envelope().eventId(),
                        p.envelope().type(),
                        attempts,
                        retryAt,
                        error);
            }
            return false;
        }
    }

    Duration backoff(int attempts) {
        long seconds = 1L << Math.min(attempts, 20);
        Duration wait = Duration.ofSeconds(seconds);
        return wait.compareTo(settings.maxBackoff()) > 0 ? settings.maxBackoff() : wait;
    }

    private Pending read(ResultSet rs) throws SQLException {
        try {
            EventEnvelope envelope = new EventEnvelope(
                    UuidBytes.fromBytes(rs.getBytes("id")),
                    rs.getString("event_type"),
                    rs.getInt("event_version"),
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("aggregate_type"),
                    UuidBytes.fromBytes(rs.getBytes("aggregate_id")),
                    UuidBytes.fromBytes(rs.getBytes("tenant_id")),
                    UuidBytes.fromBytes(rs.getBytes("workspace_id")),
                    UuidBytes.fromBytes(rs.getBytes("actor_id")),
                    rs.getString("trace_id"),
                    json.readTree(rs.getString("payload")));
            return new Pending(envelope, rs.getInt("attempts"));
        } catch (JsonProcessingException e) {
            throw new SQLException("Outbox payload is not valid JSON", e);
        }
    }

    private static String abbreviate(String s) {
        return s.length() <= 500 ? s : s.substring(0, 499) + "…";
    }
}
