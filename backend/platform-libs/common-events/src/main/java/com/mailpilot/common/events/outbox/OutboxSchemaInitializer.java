package com.mailpilot.common.events.outbox;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Creates the outbox tables at startup. <b>Tests and libraries only</b> ({@code mailpilot.events.create-schema=true}):
 * services create them with a Flyway migration, so schema changes stay versioned.
 */
public class OutboxSchemaInitializer implements InitializingBean {

    private final JdbcTemplate jdbc;
    private final OutboxTables tables;

    public OutboxSchemaInitializer(JdbcTemplate jdbc, OutboxTables tables) {
        this.jdbc = jdbc;
        this.tables = tables;
    }

    @Override
    public void afterPropertiesSet() {
        // comments first: they may contain ';' (the schema has no string literals with "--")
        String withoutComments = tables.schemaSql()
                .lines()
                .map(line -> line.replaceFirst("--.*$", ""))
                .reduce("", (x, y) -> x + "\n" + y);
        for (String statement : withoutComments.split(";")) {
            String sql = statement.strip();
            if (!sql.isEmpty()) {
                jdbc.execute(sql);
            }
        }
    }
}
