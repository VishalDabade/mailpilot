package com.mailpilot.common.audit.event;

import com.mailpilot.common.audit.AuditedEntity;
import java.math.BigDecimal;
import java.time.temporal.TemporalAccessor;
import java.util.Collection;

/** Converts entity property values into stable, JSON-friendly audit values. */
final class AuditValues {

    private AuditValues() {}

    static Object normalize(Object value) {
        if (value == null || value instanceof Boolean || value instanceof Integer || value instanceof Long) {
            return value;
        }
        if (value instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Enum<?> e) {
            return e.name();
        }
        if (value instanceof AuditedEntity related) {
            return String.valueOf(related.getId());
        }
        if (value instanceof Collection<?>) {
            return "[collection]";
        }
        if (value instanceof TemporalAccessor || value instanceof CharSequence) {
            return value.toString();
        }
        return value.toString();
    }
}
