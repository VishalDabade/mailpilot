package com.mailpilot.common.events;

import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.TraceIds;
import com.mailpilot.common.web.UuidBytes;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs a consumer's handler at most once per (consumer, event id). The {@code processed_event} row
 * and the handler's changes commit together, so a redelivered or duplicated event is skipped and a
 * failed handler leaves no trace (the broker redelivers it). The event's tenant, workspace, actor and
 * trace id are bound while the handler runs, so {@code @TenantId} filtering works as in a request.
 */
public class IdempotentConsumer {

    private static final Pattern CONSUMER = Pattern.compile("[a-z][a-z0-9.-]{2,99}");

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public IdempotentConsumer(JdbcClient jdbc, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * @param consumer stable name of the consuming handler, e.g. {@code audience.suppress-on-bounce}
     * @return true if the handler ran, false if this consumer had already processed the event
     */
    public boolean handleOnce(String consumer, EventEnvelope event, Consumer<EventEnvelope> handler) {
        if (consumer == null || !CONSUMER.matcher(consumer).matches()) {
            throw new IllegalArgumentException(
                    "Consumer name must be lower-case, e.g. audience.suppress-on-bounce: " + consumer);
        }
        // Bind before the transaction starts: Hibernate fixes a session's tenant when the session opens.
        String previousTrace = MDC.get(TraceIds.MDC_KEY);
        Boolean ran;
        try (TenantContext.Scope ignored = TenantContext.bind(event.tenantId(), event.workspaceId(), event.actor())) {
            if (event.traceId() != null) {
                MDC.put(TraceIds.MDC_KEY, event.traceId());
            }
            ran = tx.execute(status -> {
                try {
                    jdbc.sql("INSERT INTO processed_event (consumer, event_id, processed_at) VALUES (?, ?, ?)")
                            .params(consumer, UuidBytes.toBytes(event.eventId()), Timestamp.from(clock.instant()))
                            .update();
                } catch (DuplicateKeyException duplicate) {
                    return false;
                }
                handler.accept(event);
                return true;
            });
        } finally {
            if (previousTrace == null) {
                MDC.remove(TraceIds.MDC_KEY);
            } else {
                MDC.put(TraceIds.MDC_KEY, previousTrace);
            }
        }
        return Boolean.TRUE.equals(ran);
    }
}
