package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.audience.contact.domain.ContactSource;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.contact.domain.ContactTag;
import com.mailpilot.audience.field.application.CustomValues;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.FieldType;
import com.mailpilot.audience.group.domain.GroupMember;
import com.mailpilot.audience.list.domain.ListMember;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.FilterOperator;
import com.mailpilot.common.web.query.PageQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.hibernate.query.criteria.JpaExpression;
import org.springframework.data.jpa.domain.Specification;

/**
 * Database-side filtering of the contact list. Filters: status, source, country (eq, in), tagId (eq,
 * in: has any of the tags), listId (eq, in: on any of the lists), groupId (eq, in: in any of the groups),
 * ownerId (eq, in), createdAt and updatedAt (gte, gt, lte, lt, between; ISO
 * instants). Custom field conditions come separately as {@code key:op:value}. Search {@code q}: email,
 * name or company, anywhere in them.
 */
final class ContactSpecifications {

    static final List<String> SORTABLE = List.of(
            "email",
            "firstName",
            "lastName",
            "company",
            "jobTitle",
            "country",
            "state",
            "city",
            "status",
            "createdAt",
            "updatedAt");

    private ContactSpecifications() {}

    static Specification<Contact> of(
            PageQuery query, List<CustomFilter> custom, Map<String, CustomField> fields, Optional<UUID> owner) {
        List<Specification<Contact>> parts = new ArrayList<>();
        owner.ifPresent(me -> parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), me)));
        for (FilterCriterion f : query.filters()) {
            parts.add(filter(f));
        }
        for (CustomFilter c : custom) {
            CustomField field = fields.get(c.key());
            if (field == null) {
                throw bad("custom", "UNKNOWN_FIELD", "There is no custom field '" + c.key() + "'");
            }
            parts.add(customFilter(field, c));
        }
        query.search()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .ifPresent(text -> parts.add((root, cq, cb) ->
                        cb.like(root.get("searchText"), "%" + escape(text.toLowerCase(Locale.ROOT)) + "%", '\\')));
        return Specification.allOf(parts);
    }

    private static Specification<Contact> filter(FilterCriterion f) {
        return switch (f.field()) {
            case "status" -> in(f, "status", v -> ContactStatus.valueOf(v.toUpperCase(Locale.ROOT)));
            case "source" -> in(f, "source", v -> ContactSource.valueOf(v.toUpperCase(Locale.ROOT)));
            case "country" -> in(f, "country", v -> v.toUpperCase(Locale.ROOT));
            case "ownerId" -> in(f, "createdBy", UUID::fromString);
            case "tagId" -> {
                List<UUID> tags = values(f, UUID::fromString);
                yield (root, cq, cb) -> {
                    Subquery<Integer> sub = cq.subquery(Integer.class);
                    Root<ContactTag> ct = sub.from(ContactTag.class);
                    sub.select(cb.literal(1))
                            .where(
                                    cb.equal(ct.get("key").get("contactId"), root.get("id")),
                                    ct.get("key").get("tagId").in(tags));
                    return cb.exists(sub);
                };
            }
            case "listId" -> {
                List<UUID> lists = values(f, UUID::fromString);
                yield (root, cq, cb) -> {
                    Subquery<Integer> sub = cq.subquery(Integer.class);
                    Root<ListMember> m = sub.from(ListMember.class);
                    sub.select(cb.literal(1))
                            .where(
                                    cb.equal(m.get("key").get("contactId"), root.get("id")),
                                    m.get("key").get("listId").in(lists));
                    return cb.exists(sub);
                };
            }
            case "groupId" -> {
                List<UUID> groups = values(f, UUID::fromString);
                yield (root, cq, cb) -> {
                    Subquery<Integer> sub = cq.subquery(Integer.class);
                    Root<GroupMember> m = sub.from(GroupMember.class);
                    sub.select(cb.literal(1))
                            .where(
                                    cb.equal(m.get("key").get("contactId"), root.get("id")),
                                    m.get("key").get("groupId").in(groups));
                    return cb.exists(sub);
                };
            }
            case "createdAt", "updatedAt" -> time(f);
            default -> throw bad(f.field(), "NOT_FILTERABLE", "cannot filter by '" + f.field() + "'");
        };
    }

    private static <T> Specification<Contact> in(FilterCriterion f, String attribute, Function<String, T> parse) {
        List<T> values = values(f, parse);
        return (root, cq, cb) -> root.get(attribute).in(values);
    }

    private static Specification<Contact> time(FilterCriterion f) {
        List<Instant> at = parse(f, Instant::parse);
        return (root, cq, cb) -> {
            Expression<Instant> t = root.get(f.field());
            return switch (f.operator()) {
                case GTE -> cb.greaterThanOrEqualTo(t, at.getFirst());
                case GT -> cb.greaterThan(t, at.getFirst());
                case LTE -> cb.lessThanOrEqualTo(t, at.getFirst());
                case LT -> cb.lessThan(t, at.getFirst());
                case BETWEEN -> cb.between(t, at.get(0), at.get(1));
                default -> throw unsupported(f.field(), f.operator().name());
            };
        };
    }

    private static Specification<Contact> customFilter(CustomField field, CustomFilter c) {
        String op = c.operator().toLowerCase(Locale.ROOT);
        String value = c.value();
        if (!op.equals("null") && !CustomValues.fits(field, value)) {
            throw bad("custom", "INVALID_VALUE", "'" + value + "' does not fit " + field.getLabel());
        }
        return (root, cq, cb) -> {
            Expression<String> text = cb.function(
                    "jsonb_extract_path_text", String.class, root.get("custom"), cb.literal(field.getKey()));
            return switch (op) {
                case "null" -> Boolean.parseBoolean(value) ? cb.isNull(text) : cb.isNotNull(text);
                case "eq", "ne" -> {
                    Predicate p = equal(cb, field, text, value);
                    yield op.equals("eq") ? p : cb.or(cb.isNull(text), cb.not(p));
                }
                case "like" -> {
                    if (field.getType() != FieldType.TEXT) {
                        throw unsupported("custom", op);
                    }
                    yield cb.like(cb.lower(text), "%" + escape(value.toLowerCase(Locale.ROOT)) + "%", '\\');
                }
                case "gt", "gte", "lt", "lte" -> compare(cb, field, text, op, value);
                default -> throw unsupported("custom", op);
            };
        };
    }

    private static Predicate equal(CriteriaBuilder cb, CustomField field, Expression<String> text, String value) {
        return switch (field.getType()) {
            case TEXT, CHOICE -> cb.equal(cb.lower(text), value.trim().toLowerCase(Locale.ROOT));
            case NUMBER -> cb.equal(number(text), Double.valueOf(value.trim()));
            case BOOLEAN, DATE -> cb.equal(text, String.valueOf(CustomValues.stored(field, value)));
        };
    }

    private static Predicate compare(
            CriteriaBuilder cb, CustomField field, Expression<String> text, String op, String value) {
        if (field.getType() == FieldType.NUMBER) {
            Expression<Double> n = number(text);
            double v = Double.parseDouble(value.trim());
            return switch (op) {
                case "gt" -> cb.greaterThan(n, v);
                case "gte" -> cb.greaterThanOrEqualTo(n, v);
                case "lt" -> cb.lessThan(n, v);
                default -> cb.lessThanOrEqualTo(n, v);
            };
        }
        if (field.getType() == FieldType.DATE) {
            String v = String.valueOf(CustomValues.stored(field, value));
            return switch (op) {
                case "gt" -> cb.greaterThan(text, v);
                case "gte" -> cb.greaterThanOrEqualTo(text, v);
                case "lt" -> cb.lessThan(text, v);
                default -> cb.lessThanOrEqualTo(text, v);
            };
        }
        throw unsupported("custom", op);
    }

    /** A real SQL cast: Criteria's as() only changes the Java type. Values are checked as numbers on save. */
    private static Expression<Double> number(Expression<String> text) {
        return ((JpaExpression<String>) text).cast(Double.class);
    }

    /** eq and in only; values are checked, so a typo is a 400, not an empty page. */
    private static <T> List<T> values(FilterCriterion f, Function<String, T> parse) {
        if (f.operator() != FilterOperator.EQ && f.operator() != FilterOperator.IN) {
            throw unsupported(f.field(), f.operator().name());
        }
        return parse(f, parse);
    }

    private static <T> List<T> parse(FilterCriterion f, Function<String, T> parse) {
        try {
            return f.values().stream().map(String::trim).map(parse).toList();
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw bad(f.field(), "INVALID_VALUE", "invalid value for '" + f.field() + "'");
        }
    }

    static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BadRequestException unsupported(String field, String op) {
        return bad(
                field,
                "UNSUPPORTED_OPERATOR",
                "'" + op.toLowerCase(Locale.ROOT) + "' is not supported for '" + field + "'");
    }

    private static BadRequestException bad(String field, String code, String message) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY, message, List.of(new ApiFieldError(field, code, message)));
    }
}
