package com.mailpilot.common.web.query;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Sort;

/** Parses and validates list query parameters. Collects all problems and reports them together. */
public class PageQueryParser {

    static final int MAX_SEARCH_LENGTH = 200;
    static final int MAX_FILTERS = 20;
    static final int MAX_SORTS = 5;

    private final int defaultSize;
    private final int maxSize;

    public PageQueryParser(int defaultSize, int maxSize) {
        if (defaultSize < 1 || maxSize < defaultSize) {
            throw new IllegalArgumentException("Require 1 <= defaultSize <= maxSize");
        }
        this.defaultSize = defaultSize;
        this.maxSize = maxSize;
    }

    public PageQuery parse(Map<String, String[]> params, QuerySpec spec) {
        Set<String> sortable = spec == null ? Set.of() : Set.of(spec.sortable());
        Set<String> filterable = spec == null ? Set.of() : Set.of(spec.filterable());
        List<ApiFieldError> errors = new ArrayList<>();

        int page = parseInt(first(params, "page"), 0, "page", 0, Integer.MAX_VALUE, errors);
        int size = parseInt(first(params, "size"), defaultSize, "size", 1, maxSize, errors);

        String[] sortParams = params.getOrDefault("sort", new String[0]);
        if (sortParams.length == 0 && spec != null && !spec.defaultSort().isBlank()) {
            sortParams = new String[] {spec.defaultSort()};
        }
        List<Sort.Order> sort = parseSort(sortParams, sortable, errors);
        List<FilterCriterion> filters = parseFilters(params.getOrDefault("filter", new String[0]), filterable, errors);
        String q = parseSearch(first(params, "q"), spec != null && spec.searchable(), errors);

        if (!errors.isEmpty()) {
            throw new BadRequestException(ErrorCodes.INVALID_QUERY, "Invalid list query", errors);
        }
        return new PageQuery(page, size, sort, filters, q);
    }

    private static List<Sort.Order> parseSort(String[] values, Set<String> sortable, List<ApiFieldError> errors) {
        List<Sort.Order> orders = new ArrayList<>();
        if (values.length > MAX_SORTS) {
            errors.add(new ApiFieldError("sort", "TOO_MANY", "at most " + MAX_SORTS + " sort fields"));
            return orders;
        }
        for (String raw : values) {
            String[] parts = raw.split(",", -1);
            String field = parts[0].trim();
            if (!sortable.contains(field)) {
                errors.add(new ApiFieldError("sort", "NOT_SORTABLE", "cannot sort by '" + field + "'"));
                continue;
            }
            if (parts.length == 1) {
                orders.add(Sort.Order.asc(field));
            } else if (parts.length == 2 && isDirection(parts[1])) {
                orders.add(new Sort.Order(Sort.Direction.fromString(parts[1].trim()), field));
            } else {
                errors.add(new ApiFieldError("sort", "INVALID_FORMAT", "use field or field,asc|desc"));
            }
        }
        return orders;
    }

    private static List<FilterCriterion> parseFilters(
            String[] values, Set<String> filterable, List<ApiFieldError> errors) {
        List<FilterCriterion> filters = new ArrayList<>();
        if (values.length > MAX_FILTERS) {
            errors.add(new ApiFieldError("filter", "TOO_MANY", "at most " + MAX_FILTERS + " filters"));
            return filters;
        }
        for (String raw : values) {
            String[] parts = raw.split(":", 3);
            if (parts.length != 3 || parts[0].isBlank()) {
                errors.add(new ApiFieldError("filter", "INVALID_FORMAT", "use field:operator:value"));
                continue;
            }
            String field = parts[0].trim();
            if (!filterable.contains(field)) {
                errors.add(new ApiFieldError("filter", "NOT_FILTERABLE", "cannot filter by '" + field + "'"));
                continue;
            }
            FilterOperator op = FilterOperator.parse(parts[1]).orElse(null);
            if (op == null) {
                errors.add(new ApiFieldError("filter", "UNKNOWN_OPERATOR", "unknown operator '" + parts[1] + "'"));
                continue;
            }
            List<String> vals = op.isMultiValued()
                    ? Arrays.stream(parts[2].split(",", -1)).map(String::trim).toList()
                    : List.of(parts[2]);
            if (vals.size() < op.minValues()
                    || vals.size() > op.maxValues()
                    || vals.stream().anyMatch(String::isEmpty)) {
                errors.add(new ApiFieldError(
                        "filter",
                        "INVALID_VALUE",
                        "'" + field + "' " + op.name().toLowerCase(Locale.ROOT) + " needs " + valueCountText(op)));
                continue;
            }
            if (op == FilterOperator.NULL && !vals.getFirst().matches("(?i)true|false")) {
                errors.add(new ApiFieldError("filter", "INVALID_VALUE", "null operator takes true or false"));
                continue;
            }
            filters.add(new FilterCriterion(field, op, vals));
        }
        return filters;
    }

    private static String parseSearch(String q, boolean searchable, List<ApiFieldError> errors) {
        if (q == null || q.isBlank()) {
            return null;
        }
        if (!searchable) {
            errors.add(new ApiFieldError("q", "NOT_SEARCHABLE", "free-text search is not supported here"));
            return null;
        }
        String trimmed = q.trim();
        if (trimmed.length() > MAX_SEARCH_LENGTH) {
            errors.add(new ApiFieldError("q", "TOO_LONG", "at most " + MAX_SEARCH_LENGTH + " characters"));
            return null;
        }
        return trimmed;
    }

    private static int parseInt(String raw, int dflt, String name, int min, int max, List<ApiFieldError> errors) {
        if (raw == null || raw.isBlank()) {
            return dflt;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < min || value > max) {
                errors.add(new ApiFieldError(name, "OUT_OF_RANGE", "must be between " + min + " and " + max));
                return dflt;
            }
            return value;
        } catch (NumberFormatException e) {
            errors.add(new ApiFieldError(name, "INVALID_FORMAT", "must be a whole number"));
            return dflt;
        }
    }

    private static String first(Map<String, String[]> params, String name) {
        String[] values = params.get(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    private static boolean isDirection(String s) {
        String d = s.trim().toLowerCase(Locale.ROOT);
        return d.equals("asc") || d.equals("desc");
    }

    private static String valueCountText(FilterOperator op) {
        return op.minValues() == op.maxValues()
                ? op.minValues() + " value(s)"
                : op.minValues() + " to " + op.maxValues() + " values";
    }
}
