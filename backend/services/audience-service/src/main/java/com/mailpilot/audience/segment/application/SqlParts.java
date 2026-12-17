package com.mailpilot.audience.segment.application;

import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** SQL text with its parameters, built up piece by piece and bound in order; never values in the text. */
public final class SqlParts {

    private SqlParts() {}

    /** A piece of SQL and the values of its {@code ?} in order. */
    public record SqlPart(String sql, List<Object> args) {

        public SqlPart {
            args = List.copyOf(args);
        }

        public static SqlPart of(String sql, Object... args) {
            return new SqlPart(sql, List.of(args));
        }
    }

    /** A uuid[] parameter. */
    public record UuidArray(Collection<UUID> values) {}

    /** A text[] parameter. */
    public record TextArray(Collection<String> values) {}

    /** A uuid parameter that may be null (bound with its type, so {@code cast(? as uuid)} works). */
    public record NullableUuid(UUID value) {}

    /** Collects SQL text and parameters. */
    public static final class Builder {

        private final StringBuilder sql = new StringBuilder();
        private final List<Object> args = new ArrayList<>();

        public Builder add(String text, Object... values) {
            sql.append(text);
            args.addAll(List.of(values));
            return this;
        }

        public Builder add(SqlPart part) {
            sql.append(part.sql());
            args.addAll(part.args());
            return this;
        }

        public String sql() {
            return sql.toString();
        }

        public List<Object> args() {
            return List.copyOf(args);
        }
    }

    public static void bind(PreparedStatement ps, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) {
            Object a = args.get(i);
            int at = i + 1;
            if (a instanceof UuidArray u) {
                Array array =
                        ps.getConnection().createArrayOf("uuid", u.values().toArray());
                ps.setArray(at, array);
            } else if (a instanceof TextArray t) {
                Array array =
                        ps.getConnection().createArrayOf("text", t.values().toArray());
                ps.setArray(at, array);
            } else if (a instanceof NullableUuid n) {
                if (n.value() == null) {
                    ps.setNull(at, Types.OTHER);
                } else {
                    ps.setObject(at, n.value());
                }
            } else if (a == null) {
                ps.setNull(at, Types.OTHER);
            } else {
                ps.setObject(at, a);
            }
        }
    }
}
