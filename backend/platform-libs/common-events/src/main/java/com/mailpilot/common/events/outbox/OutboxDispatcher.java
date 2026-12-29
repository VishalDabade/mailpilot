package com.mailpilot.common.events.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Delivers outbox events to this service's {@link EventHandler}s.
 *
 * <ol>
 *   <li><b>Claim</b> (short transaction): {@code SELECT … FOR UPDATE SKIP LOCKED} due events, mark them
 *       PROCESSING with a lease. Several instances never claim the same event.</li>
 *   <li><b>Handle</b>: each matching handler in its own transaction, recording
 *       (handler, event) in the processed-event table in that same transaction, so a handler's work
 *       and its "done" mark commit together, exactly once.</li>
 *   <li><b>Settle</b>: all handlers done → DELIVERED; a failure → back to PENDING with exponential
 *       backoff (handlers that already succeeded are skipped next time); too many failures → DEAD.</li>
 * </ol>
 */
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate claimTx;
    private final TransactionTemplate handlerTx;
    private final List<EventHandler> handlers;
    private final ObjectMapper mapper;
    private final OutboxProperties props;
    private final Clock clock;
    private final OutboxTables tables;
    private final String claimSql;
    private final String loadSql;

    public OutboxDispatcher(
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            List<EventHandler> handlers,
            ObjectMapper mapper,
            OutboxProperties props,
            Clock clock,
            OutboxTables tables) {
        this.jdbc = jdbc;
        this.tables = tables;
        this.claimSql = "select id from " + tables.outbox()
                + " where (status = 'PENDING' and next_attempt_at <= ?)"
                + "    or (status = 'PROCESSING' and locked_until < ?)"
                + " order by occurred_at limit ? for update skip locked";
        this.loadSql = "select id, event_type, source, subject, occurred_at, correlation_id, actor_id,"
                + " payload, attempts from " + tables.outbox() + " where id = ?";
        this.claimTx = new TransactionTemplate(txManager);
        this.handlerTx = new TransactionTemplate(txManager);
        this.handlerTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.handlers = List.copyOf(handlers);
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    /** One poll. Returns how many events were claimed (0 = nothing due). */
    public int dispatchOnce() {
        List<UUID> claimed = claim();
        for (UUID id : claimed) {
            process(id);
        }
        return claimed.size();
    }

    private List<UUID> claim() {
        return claimTx.execute(status -> {
            OffsetDateTime now = now();
            List<UUID> ids = jdbc.query(claimSql, (rs, i) -> rs.getObject(1, UUID.class), now, now, props.batchSize());
            OffsetDateTime leaseEnd = Sql.ts(clock.instant().plus(props.lease()));
            for (UUID id : ids) {
                jdbc.update(
                        "update " + tables.outbox() + " set status = 'PROCESSING', locked_until = ? where id = ?",
                        leaseEnd,
                        id);
            }
            return ids;
        });
    }

    private void process(UUID rawId) {
        StoredEvent stored = jdbc.queryForObject(loadSql, this::map, rawId);
        List<EventHandler> matching =
                handlers.stream().filter(h -> h.handles(stored.envelope.type())).toList();
        try {
            for (EventHandler handler : matching) {
                runHandler(handler, stored.envelope);
            }
            jdbc.update(
                    "update " + tables.outbox() + " set status = 'DELIVERED', delivered_at = ?, locked_until = null,"
                            + " last_error = null where id = ?",
                    now(),
                    rawId);
        } catch (Exception e) {
            fail(rawId, stored, e);
        }
    }

    private void runHandler(EventHandler handler, EventEnvelope event) throws Exception {
        if (!handler.transactional()) {
            runOutsideTransaction(handler, event);
            return;
        }
        Exception[] failure = new Exception[1];
        Runnable work = () -> handlerTx.executeWithoutResult(status -> {
            UUID id = event.id();
            Integer done = jdbc.queryForObject(
                    "select count(*) from " + tables.processed() + " where handler = ? and event_id = ?",
                    Integer.class,
                    handler.name(),
                    id);
            if (done != null && done > 0) {
                return;
            }
            try {
                handler.handle(event);
            } catch (Exception e) {
                failure[0] = e;
                status.setRollbackOnly();
                return;
            }
            jdbc.update(
                    "insert into " + tables.processed() + " (handler, event_id, processed_at) values (?, ?, ?)",
                    handler.name(),
                    id,
                    now());
        });
        work.run();
        if (failure[0] != null) {
            throw new HandlerFailedException(handler.name(), failure[0]);
        }
    }

    /**
     * A handler that writes nothing (an HTTP push): the call holds no database connection, which a slow or
     * unreachable service would otherwise keep busy for the whole timeout. Done at most once, as before:
     * skipped when already marked, marked once it succeeded (a failure retries the event later).
     */
    private void runOutsideTransaction(EventHandler handler, EventEnvelope event) throws Exception {
        UUID id = event.id();
        Integer done = jdbc.queryForObject(
                "select count(*) from " + tables.processed() + " where handler = ? and event_id = ?",
                Integer.class,
                handler.name(),
                id);
        if (done != null && done > 0) {
            return;
        }
        try {
            handler.handle(event);
        } catch (Exception e) {
            throw new HandlerFailedException(handler.name(), e);
        }
        jdbc.update(
                "insert into " + tables.processed() + " (handler, event_id, processed_at) values (?, ?, ?)"
                        + " on conflict do nothing",
                handler.name(),
                id,
                now());
    }

    private void fail(UUID rawId, StoredEvent stored, Exception e) {
        int attempts = stored.attempts + 1;
        String error = truncate(e.getMessage() == null ? e.toString() : e.getMessage());
        if (attempts >= props.maxAttempts()) {
            log.error(
                    "Event {} ({}) is DEAD after {} attempts: {}",
                    stored.envelope.id(),
                    stored.envelope.type(),
                    attempts,
                    error);
            jdbc.update(
                    "update " + tables.outbox()
                            + " set status = 'DEAD', attempts = ?, last_error = ?, locked_until = null"
                            + " where id = ?",
                    attempts,
                    error,
                    rawId);
            return;
        }
        Instant next = Instant.now(clock).plus(props.backoffAfter(attempts));
        log.warn(
                "Event {} ({}) failed, attempt {}/{}, retry at {}: {}",
                stored.envelope.id(),
                stored.envelope.type(),
                attempts,
                props.maxAttempts(),
                next,
                error);
        jdbc.update(
                "update " + tables.outbox()
                        + " set status = 'PENDING', attempts = ?, next_attempt_at = ?, last_error = ?,"
                        + " locked_until = null where id = ?",
                attempts,
                Sql.ts(next),
                error,
                rawId);
    }

    /** Deletes delivered events past retention. DEAD events stay until someone looks at them. */
    public int purgeDelivered() {
        OffsetDateTime cutoff = Sql.ts(clock.instant().minus(props.retention()));
        return jdbc.update(
                "delete from " + tables.outbox() + " where status = 'DELIVERED' and delivered_at < ?", cutoff);
    }

    /** Puts a DEAD event back in the queue, e.g. after fixing the bug that killed it. */
    public boolean retryDead(UUID eventId) {
        return jdbc.update(
                        "update " + tables.outbox() + " set status = 'PENDING', attempts = 0, next_attempt_at = ?"
                                + " where id = ? and status = 'DEAD'",
                        now(),
                        eventId)
                == 1;
    }

    private StoredEvent map(ResultSet rs, int row) throws SQLException {
        try {
            EventEnvelope envelope = new EventEnvelope(
                    rs.getObject("id", UUID.class),
                    rs.getString("event_type"),
                    rs.getString("source"),
                    rs.getString("subject"),
                    rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                    rs.getString("correlation_id"),
                    rs.getObject("actor_id", UUID.class),
                    mapper.readTree(rs.getString("payload")));
            return new StoredEvent(envelope, rs.getInt("attempts"));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new SQLException("Unreadable payload", e);
        }
    }

    private OffsetDateTime now() {
        return Sql.ts(clock.instant());
    }

    private static String truncate(String s) {
        return s.length() <= 1000 ? s : s.substring(0, 1000);
    }

    private record StoredEvent(EventEnvelope envelope, int attempts) {}

    /** A handler threw; wraps the cause with the handler name for the error column. */
    static final class HandlerFailedException extends Exception {
        HandlerFailedException(String handler, Exception cause) {
            super(handler + ": " + (cause.getMessage() == null ? cause.toString() : cause.getMessage()), cause);
        }
    }
}
