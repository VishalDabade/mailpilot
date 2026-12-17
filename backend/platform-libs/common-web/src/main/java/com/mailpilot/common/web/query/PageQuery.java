package com.mailpilot.common.web.query;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Parsed list query: {@code ?page=0&size=20&sort=lastName,asc&filter=status:eq:ACTIVE&q=text}.
 * Declare it as a controller parameter together with {@link QuerySpec}; only whitelisted fields
 * are accepted.
 */
public record PageQuery(int page, int size, List<Sort.Order> sort, List<FilterCriterion> filters, String q) {

    public PageQuery {
        sort = List.copyOf(sort);
        filters = List.copyOf(filters);
    }

    public Pageable toPageable() {
        return PageRequest.of(page, size, Sort.by(sort));
    }

    public List<FilterCriterion> filtersFor(String field) {
        return filters.stream().filter(f -> f.field().equals(field)).toList();
    }

    public Optional<String> search() {
        return Optional.ofNullable(q);
    }
}
