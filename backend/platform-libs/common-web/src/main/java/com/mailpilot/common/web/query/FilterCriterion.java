package com.mailpilot.common.web.query;

import java.util.List;

/**
 * One parsed filter. Values stay as strings; the owning service converts them to the field's type
 * when it builds the query (JPA Specification helper arrives in Sprint 4).
 */
public record FilterCriterion(String field, FilterOperator operator, List<String> values) {

    public FilterCriterion {
        values = List.copyOf(values);
    }

    public String value() {
        return values.getFirst();
    }
}
