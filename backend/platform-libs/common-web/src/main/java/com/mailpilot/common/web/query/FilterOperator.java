package com.mailpilot.common.web.query;

import java.util.Locale;
import java.util.Optional;

/** Operators allowed in {@code filter=field:op:value} (ADR 0004). */
public enum FilterOperator {
    EQ(1, 1),
    NE(1, 1),
    GT(1, 1),
    GTE(1, 1),
    LT(1, 1),
    LTE(1, 1),
    LIKE(1, 1),
    IN(1, 100),
    BETWEEN(2, 2),
    /** {@code field:null:true} → IS NULL, {@code field:null:false} → IS NOT NULL. */
    NULL(1, 1);

    private final int minValues;
    private final int maxValues;

    FilterOperator(int minValues, int maxValues) {
        this.minValues = minValues;
        this.maxValues = maxValues;
    }

    public int minValues() {
        return minValues;
    }

    public int maxValues() {
        return maxValues;
    }

    /** Whether the value part is a comma-separated list. */
    public boolean isMultiValued() {
        return maxValues > 1;
    }

    public static Optional<FilterOperator> parse(String token) {
        if (token == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(token.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
