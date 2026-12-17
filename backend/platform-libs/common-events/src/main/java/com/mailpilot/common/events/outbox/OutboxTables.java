package com.mailpilot.common.events.outbox;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The outbox table names of one service. All services share one schema, so each has its own tables named after
 * {@code mailpilot.service-prefix}: {@code identity_outbox_event}, {@code identity_processed_event}.
 */
public record OutboxTables(String prefix, String outbox, String processed) {

    /** Lower case, starts with a letter, short enough to leave room for index names (63-character limit). */
    private static final Pattern PREFIX = Pattern.compile("^[a-z][a-z0-9_]{0,29}$");

    private static final String SCHEMA_RESOURCE = "/META-INF/mailpilot/events-schema.sql";

    public static OutboxTables forPrefix(String prefix) {
        if (prefix == null || !PREFIX.matcher(prefix).matches()) {
            throw new IllegalStateException("mailpilot.service-prefix must be set to the service's table prefix"
                    + " (lower case letters, digits and _; e.g. identity), got: " + prefix);
        }
        return new OutboxTables(prefix, prefix + "_outbox_event", prefix + "_processed_event");
    }

    /** The DDL for these tables, from the template every service copies into its Flyway migration. */
    public String schemaSql() {
        try (InputStream in = OutboxTables.class.getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(SCHEMA_RESOURCE + " is missing from common-events");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("${prefix}", prefix);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
