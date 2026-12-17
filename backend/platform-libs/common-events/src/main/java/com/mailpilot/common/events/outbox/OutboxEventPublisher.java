package com.mailpilot.common.events.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventActorResolver;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.trace.TraceIds;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Inserts into the service's outbox table through JDBC on the transaction's own connection. JDBC rather
 * than JPA so it also works from inside Hibernate flush events (audit), where persisting another
 * entity is not allowed.
 */
public class OutboxEventPublisher implements EventPublisher {

    static final Pattern TYPE = Pattern.compile("^[a-z][a-z0-9-]*(\\.[a-z][a-z0-9_-]*){2,}\\.v[0-9]+$");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final EventActorResolver actors;
    private final Clock clock;
    private final String source;
    private final String insert;

    public OutboxEventPublisher(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            EventActorResolver actors,
            Clock clock,
            String source,
            OutboxTables tables) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.actors = actors;
        this.clock = clock;
        this.source = source;
        this.insert = "insert into " + tables.outbox()
                + " (id, event_type, source, subject, occurred_at, correlation_id, actor_id, payload, status,"
                + " attempts, next_attempt_at) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'PENDING', 0, ?)";
    }

    @Override
    public UUID publish(String type, String subject, Object data) {
        if (type == null || !TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException(
                    "Event type must look like '<service>.<aggregate>.<event>.v<n>', got '" + type + "'");
        }
        if (subject == null || subject.isBlank() || subject.length() > 200) {
            throw new IllegalArgumentException("Event subject must be 1-200 characters");
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "Events must be published inside the transaction that makes the change (" + type + ")");
        }
        UUID id = UuidV7.generate();
        OffsetDateTime now = Sql.ts(clock.instant());
        String correlation = TraceIds.current();
        jdbc.update(
                insert,
                id,
                type,
                source,
                subject,
                now,
                correlation != null && correlation.length() <= 64 ? correlation : null,
                actors.currentActor().orElse(null),
                toJson(data),
                now);
        return id;
    }

    private String toJson(Object data) {
        try {
            return mapper.writeValueAsString(data == null ? Map.of() : data);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Event payload is not serializable to JSON", e);
        }
    }
}
