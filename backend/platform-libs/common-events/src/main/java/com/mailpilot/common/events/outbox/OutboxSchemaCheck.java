package com.mailpilot.common.events.outbox;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Fails fast at startup, with instructions, when the service's outbox tables are missing. */
public class OutboxSchemaCheck implements SmartInitializingSingleton {

    private final JdbcTemplate jdbc;
    private final OutboxTables tables;

    public OutboxSchemaCheck(JdbcTemplate jdbc, OutboxTables tables) {
        this.jdbc = jdbc;
        this.tables = tables;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            jdbc.queryForList("select id from " + tables.outbox() + " where 1 = 0");
            jdbc.queryForList("select event_id from " + tables.processed() + " where 1 = 0");
        } catch (DataAccessException e) {
            throw new IllegalStateException(
                    "common-events needs the tables " + tables.outbox() + " and " + tables.processed()
                            + ". Copy META-INF/mailpilot/events-schema.sql (common-events jar) into a Flyway"
                            + " migration of this service, with " + tables.prefix() + " in place of ${prefix}.",
                    e);
        }
    }
}
