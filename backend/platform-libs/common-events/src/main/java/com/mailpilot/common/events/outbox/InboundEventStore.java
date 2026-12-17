package com.mailpilot.common.events.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import java.time.Clock;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Stores an event received from another service in this service's outbox, under the sender's
 * event id, so local handlers run it with the usual retries and idempotency. Receiving the same
 * event twice stores it once.
 */
public class InboundEventStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final String insert;

    public InboundEventStore(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock, OutboxTables tables) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
        this.insert = "insert into " + tables.outbox()
                + " (id, event_type, source, subject, occurred_at, correlation_id, actor_id, payload, status,"
                + " attempts, next_attempt_at) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'PENDING', 0, ?)";
    }

    /** @return false when this event id was already received (duplicate delivery) */
    public boolean store(EventEnvelope event) {
        try {
            jdbc.update(
                    insert,
                    event.id(),
                    event.type(),
                    event.source(),
                    event.subject(),
                    Sql.ts(event.time()),
                    event.correlationId(),
                    event.actorId(),
                    mapper.writeValueAsString(event.data()),
                    Sql.ts(clock.instant()));
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Event payload is not valid JSON", e);
        }
    }
}
