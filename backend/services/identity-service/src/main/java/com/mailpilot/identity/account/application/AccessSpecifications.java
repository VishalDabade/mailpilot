package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.identity.account.domain.AccessEvent;
import com.mailpilot.identity.account.domain.PermissionChange;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserStatus;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.jpa.domain.Specification;

/** Database-side filtering for the user list. */
final class AccessSpecifications {

    private AccessSpecifications() {}

    static Specification<UserAccount> users(PageQuery query) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (FilterCriterion f : query.filters()) {
                switch (f.field()) {
                    case "status" ->
                        predicates.add(
                                root.get("status").in(values(f, s -> UserStatus.valueOf(s.toUpperCase(Locale.ROOT)))));
                    case "roleId" -> {
                        cq.distinct(true);
                        predicates.add(root.join("roles").get("id").in(values(f, UUID::fromString)));
                    }
                    default -> throw invalid(f.field(), "NOT_FILTERABLE", "cannot filter by '" + f.field() + "'");
                }
            }
            query.search().ifPresent(text -> {
                String pattern = like(text);
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern, '\\'),
                        cb.like(cb.lower(root.get("email")), pattern, '\\')));
            });
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /** Access log: filters userId and outcome. */
    static Specification<AccessEvent> accessEvents(PageQuery query) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (FilterCriterion f : query.filters()) {
                switch (f.field()) {
                    case "userId" -> predicates.add(root.get("userId").in(values(f, UUID::fromString)));
                    case "outcome" ->
                        predicates.add(root.get("outcome")
                                .in(values(f, s -> oneOf(s, AccessEvent.DENIED, AccessEvent.UNAUTHENTICATED))));
                    default -> throw invalid(f.field(), "NOT_FILTERABLE", "cannot filter by '" + f.field() + "'");
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /** Permission change history: filters targetType, targetId and actorId. */
    static Specification<PermissionChange> permissionChanges(PageQuery query) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (FilterCriterion f : query.filters()) {
                switch (f.field()) {
                    case "targetType" ->
                        predicates.add(root.get("targetType")
                                .in(values(f, s -> PermissionChange.TargetType.valueOf(s.toUpperCase(Locale.ROOT)))));
                    case "targetId" -> predicates.add(root.get("targetId").in(values(f, s -> s)));
                    case "actorId" -> predicates.add(root.get("actorId").in(values(f, UUID::fromString)));
                    default -> throw invalid(f.field(), "NOT_FILTERABLE", "cannot filter by '" + f.field() + "'");
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String oneOf(String value, String... allowed) {
        String upper = value.toUpperCase(Locale.ROOT);
        for (String a : allowed) {
            if (a.equals(upper)) {
                return a;
            }
        }
        throw new IllegalArgumentException(value);
    }

    /** eq and in only; values are validated, so a typo is a 400, not an empty page. */
    private static <T> List<T> values(FilterCriterion f, Function<String, T> parse) {
        switch (f.operator()) {
            case EQ, IN -> {
                List<T> parsed = new ArrayList<>();
                for (String v : f.values()) {
                    try {
                        parsed.add(parse.apply(v.trim()));
                    } catch (IllegalArgumentException e) {
                        throw invalid(f.field(), "INVALID_VALUE", "'" + v + "' is not a valid " + f.field());
                    }
                }
                return parsed;
            }
            default -> throw invalid(f.field(), "UNSUPPORTED_OPERATOR", "these filters support eq and in only");
        }
    }

    private static String like(String text) {
        String escaped = text.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static BadRequestException invalid(String field, String code, String message) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY, "Invalid list query", List.of(new ApiFieldError("filter", code, message)));
    }
}
