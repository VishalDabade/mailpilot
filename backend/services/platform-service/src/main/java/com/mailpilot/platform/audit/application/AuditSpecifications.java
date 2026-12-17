package com.mailpilot.platform.audit.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.FilterOperator;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.platform.audit.domain.AuditEntry;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.jpa.domain.Specification;

/**
 * Database-side filtering of the audit log. Filters: occurredAt (gte, gt, lte, lt, between; ISO
 * instants), actorId, action, entityType, source (eq, in), entityId (eq). Search {@code q}: the actor's
 * name or the record id.
 */
final class AuditSpecifications {

    static final Set<String> ACTIONS =
            Set.of("CREATE", "UPDATE", "SOFT_DELETE", "RESTORE", "DELETE", "REVEAL", "EXPORT", "VIEW");

    private AuditSpecifications() {}

    static Specification<AuditEntry> of(PageQuery query) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (FilterCriterion f : query.filters()) {
                switch (f.field()) {
                    case "occurredAt" -> {
                        List<Instant> at = parse(f, Instant::parse);
                        var time = root.<Instant>get("occurredAt");
                        predicates.add(
                                switch (f.operator()) {
                                    case GTE -> cb.greaterThanOrEqualTo(time, at.getFirst());
                                    case GT -> cb.greaterThan(time, at.getFirst());
                                    case LTE -> cb.lessThanOrEqualTo(time, at.getFirst());
                                    case LT -> cb.lessThan(time, at.getFirst());
                                    case BETWEEN -> cb.between(time, at.get(0), at.get(1));
                                    default -> throw unsupported(f);
                                });
                    }
                    case "actorId" -> predicates.add(root.get("actorId").in(values(f, UUID::fromString)));
                    case "action" -> predicates.add(root.get("action").in(values(f, AuditSpecifications::action)));
                    case "entityType" -> predicates.add(root.get("entityType").in(values(f, s -> s)));
                    case "source" -> predicates.add(root.get("source").in(values(f, s -> s)));
                    case "entityId" -> {
                        if (f.operator() != FilterOperator.EQ) {
                            throw unsupported(f);
                        }
                        predicates.add(cb.equal(root.get("entityId"), f.value()));
                    }
                    default -> throw invalid(f.field(), "NOT_FILTERABLE", "cannot filter by '" + f.field() + "'");
                }
            }
            query.search().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(text -> {
                String pattern = "%"
                        + text.toLowerCase(Locale.ROOT)
                                .replace("\\", "\\\\")
                                .replace("%", "\\%")
                                .replace("_", "\\_")
                        + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("actorName")), pattern, '\\'), cb.equal(root.get("entityId"), text)));
            });
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String action(String value) {
        String upper = value.toUpperCase(Locale.ROOT);
        if (!ACTIONS.contains(upper)) {
            throw new IllegalArgumentException(value);
        }
        return upper;
    }

    /** eq and in only; values are checked, so a typo is a 400, not an empty page. */
    private static <T> List<T> values(FilterCriterion f, Function<String, T> parse) {
        if (f.operator() != FilterOperator.EQ && f.operator() != FilterOperator.IN) {
            throw unsupported(f);
        }
        return parse(f, parse);
    }

    private static <T> List<T> parse(FilterCriterion f, Function<String, T> parse) {
        try {
            return f.values().stream().map(parse).toList();
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw invalid(f.field(), "INVALID_VALUE", "'" + String.join(",", f.values()) + "' is not valid here");
        }
    }

    private static BadRequestException unsupported(FilterCriterion f) {
        return invalid(
                f.field(),
                "UNSUPPORTED_OPERATOR",
                "'" + f.operator().name().toLowerCase(Locale.ROOT) + "' is not supported for " + f.field());
    }

    private static BadRequestException invalid(String field, String code, String message) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY,
                "Invalid filter",
                List.of(new ApiFieldError("filter." + field, code, message)));
    }
}
