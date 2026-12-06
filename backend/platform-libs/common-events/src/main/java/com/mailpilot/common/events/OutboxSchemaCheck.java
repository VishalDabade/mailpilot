package com.mailpilot.common.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Fails startup with a clear message when the service's Flyway migrations do not create the event
 * tables. The canonical DDL is {@code classpath:db/mailpilot/events-schema.sql}.
 */
public class OutboxSchemaCheck implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(OutboxSchemaCheck.class);

    private final JdbcClient jdbc;
    private final boolean transportPresent;

    public OutboxSchemaCheck(JdbcClient jdbc, boolean transportPresent) {
        this.jdbc = jdbc;
        this.transportPresent = transportPresent;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            jdbc.sql(
                            """
                    SELECT id, event_type, event_version, aggregate_type, aggregate_id, tenant_id, workspace_id, actor_id,
                           trace_id, payload, occurred_at, published_at, attempts, next_attempt_at, last_error
                    FROM outbox_event WHERE 1 = 0""")
                    .query()
                    .listOfRows();
            jdbc.sql("SELECT consumer, event_id, processed_at FROM processed_event WHERE 1 = 0")
                    .query()
                    .listOfRows();
        } catch (DataAccessException e) {
            throw new IllegalStateException(
                    "common-events needs the outbox_event and processed_event tables. Copy "
                            + "db/mailpilot/events-schema.sql (in common-events) into a Flyway migration of this service.",
                    e);
        }
        if (!transportPresent) {
            log.info("No EventTransport configured: domain events stay in outbox_event until a broker is connected.");
        }
    }
}
