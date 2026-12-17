package com.mailpilot.audience.segment.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * One node of a segment's rules: either a group ({@code match} with {@code conditions}, which may be groups
 * again) or a condition ({@code field}, {@code op} and its {@code values}, all as text: dates as
 * yyyy-mm-dd, numbers as written, ids as UUIDs).
 *
 * @param match ALL (every condition holds) or ANY (at least one holds); groups only
 * @param conditions the group's conditions and inner groups
 * @param field what the condition looks at, see {@link SegmentFields}; custom fields are {@code custom.<key>}
 * @param op how it compares, see {@link SegmentFields.Op}
 * @param values what it compares with; none for IS_EMPTY and the like, two for BETWEEN
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SegmentRule(String match, List<SegmentRule> conditions, String field, String op, List<String> values) {

    public static SegmentRule all(List<SegmentRule> conditions) {
        return new SegmentRule("ALL", conditions, null, null, null);
    }

    public static SegmentRule any(List<SegmentRule> conditions) {
        return new SegmentRule("ANY", conditions, null, null, null);
    }

    public static SegmentRule condition(String field, String op, String... values) {
        return new SegmentRule(null, null, field, op, List.of(values));
    }

    @JsonIgnore
    public boolean isGroup() {
        return conditions != null || match != null;
    }
}
