package com.mailpilot.audience.segment.application;

import com.mailpilot.audience.contact.domain.ContactSource;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.segment.application.SegmentFields.FieldDef;
import com.mailpilot.audience.segment.application.SegmentFields.Kind;
import com.mailpilot.audience.segment.application.SegmentFields.Op;
import com.mailpilot.audience.segment.application.SqlParts.Builder;
import com.mailpilot.audience.segment.application.SqlParts.SqlPart;
import com.mailpilot.audience.segment.application.SqlParts.TextArray;
import com.mailpilot.audience.segment.application.SqlParts.UuidArray;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Turns a segment's rules into a SQL condition on a contact aliased {@code k}. Every condition yields true
 * or false, never null, so a rule can be negated safely. "Is not" and "does not contain" include contacts
 * with no value. Dates compare by day, in UTC.
 *
 * <p>Strict (when rules are saved or previewed): any mistake is refused with a message. Lenient (when
 * saved rules are used): a condition that no longer makes sense, say on a deleted custom field, matches
 * no one and is reported in {@link #problems()}.
 */
final class SegmentCompiler {

    static final int MAX_DEPTH = 3;
    static final int MAX_CONDITIONS = 50;
    static final int MAX_VALUES = 200;
    static final int MAX_TEXT = 200;
    static final int MAX_DAYS = 3650;
    static final int MAX_CAMPAIGNS = 100;
    static final int MAX_URL = 500;

    private final Map<String, CustomField> custom;
    private final LocalDate today;
    private final boolean strict;
    private final List<String> problems = new ArrayList<>();
    private final Map<Kind, Set<UUID>> references = new EnumMap<>(Kind.class);
    private int conditions;

    SegmentCompiler(Map<String, CustomField> custom, LocalDate today, boolean strict) {
        this.custom = custom;
        this.today = today;
        this.strict = strict;
    }

    /** What was wrong with the rules (lenient only). */
    List<String> problems() {
        return problems;
    }

    /** The lists, groups, tags and owners the rules name, to check they exist. */
    Map<Kind, Set<UUID>> references() {
        return references;
    }

    int conditions() {
        return conditions;
    }

    /** The rules tidied: names upper case, values trimmed, blanks and unused values dropped. */
    static SegmentRule normalize(SegmentRule r) {
        if (r == null) {
            return SegmentRule.all(List.of());
        }
        if (r.isGroup()) {
            String match = upper(r.match());
            List<SegmentRule> inner = r.conditions() == null
                    ? List.of()
                    : r.conditions().stream()
                            .filter(java.util.Objects::nonNull)
                            .map(SegmentCompiler::normalize)
                            .toList();
            return new SegmentRule(match == null ? "ALL" : match, inner, null, null, null);
        }
        String op = upper(r.op());
        List<String> values = r.values() == null
                ? List.of()
                : r.values().stream()
                        .filter(java.util.Objects::nonNull)
                        .map(String::trim)
                        .filter(v -> !v.isEmpty())
                        .distinct()
                        .toList();
        Op known = op(op);
        if (known != null && known.arity() == 0) {
            values = List.of();
        }
        return new SegmentRule(null, null, r.field() == null ? null : r.field().trim(), op, values);
    }

    SqlPart compile(SegmentRule root) {
        if (!root.isGroup()) {
            return group(SegmentRule.all(List.of(root)), 1);
        }
        return group(root, 1);
    }

    // ---- groups

    private SqlPart group(SegmentRule g, int depth) {
        boolean any;
        if ("ALL".equals(g.match())) {
            any = false;
        } else if ("ANY".equals(g.match())) {
            any = true;
        } else {
            return fail("match", "A group must match ALL or ANY of its conditions");
        }
        List<SegmentRule> inner = g.conditions() == null ? List.of() : g.conditions();
        if (inner.isEmpty()) {
            if (depth > 1) {
                return fail("conditions", "A group has no conditions; add one or remove the group");
            }
            return SqlPart.of("true");
        }
        Builder b = new Builder().add("(");
        for (int i = 0; i < inner.size(); i++) {
            SegmentRule r = inner.get(i);
            if (i > 0) {
                b.add(any ? " or " : " and ");
            }
            if (r.isGroup()) {
                if (depth + 1 > MAX_DEPTH) {
                    b.add(fail("conditions", "Groups can go at most " + MAX_DEPTH + " levels deep"));
                } else {
                    b.add(group(r, depth + 1));
                }
            } else {
                conditions++;
                if (conditions > MAX_CONDITIONS) {
                    b.add(fail("conditions", "A segment can have at most " + MAX_CONDITIONS + " conditions"));
                } else {
                    b.add(condition(r));
                }
            }
        }
        return part(b.add(")"));
    }

    // ---- conditions

    private SqlPart condition(SegmentRule c) {
        String key = c.field() == null ? "" : c.field();
        FieldDef def;
        if (key.startsWith(SegmentFields.CUSTOM)) {
            CustomField f = custom.get(key.substring(SegmentFields.CUSTOM.length()));
            if (f == null) {
                return fail(
                        "field",
                        "The custom field '" + key.substring(SegmentFields.CUSTOM.length())
                                + "' no longer exists; its condition matches no one");
            }
            def = SegmentFields.custom(f);
        } else {
            def = SegmentFields.standard(key);
            if (def == null) {
                return fail("field", "Choose what the condition looks at");
            }
        }
        Op op = op(c.op());
        if (op == null || !def.ops().contains(op)) {
            return fail("op", def.label() + ": choose how to compare");
        }
        List<String> values = c.values() == null ? List.of() : c.values();
        String count = countProblem(op, values);
        if (count != null) {
            return fail("values", def.label() + ": " + count);
        }
        try {
            return switch (def.kind()) {
                case TEXT -> text(expr(def, key), op, values);
                case COUNTRY -> country(op, values);
                case STATUS -> set("k.status", op, names(def, values, ContactStatus.class));
                case SOURCE -> set("k.source", op, names(def, values, ContactSource.class));
                case OWNER -> owner(op, ids(Kind.OWNER, values));
                case DATE -> date(SqlPart.of("cast(" + column(key) + " at time zone 'UTC' as date)"), op, values);
                case DAY -> date(dayExpr(key), op, values);
                case NUMBER -> number(customKey(key), op, values);
                case BOOLEAN -> bool(customKey(key), op);
                case CHOICE -> choice(def, customKey(key), op, values);
                case LIST ->
                    member(
                            "select 1 from list_member m join contact_list l on l.id = m.list_id where m.contact_id = k.id"
                                    + " and l.deleted_at is null and m.list_id = any(?)",
                            op,
                            ids(Kind.LIST, values));
                case GROUP ->
                    member(
                            "select 1 from group_member m join contact_group g on g.id = m.group_id"
                                    + " where m.contact_id = k.id and g.deleted_at is null and m.group_id = any(?)",
                            op,
                            ids(Kind.GROUP, values));
                case TAG ->
                    member(
                            "select 1 from contact_tag t where t.contact_id = k.id and t.tag_id = any(?)",
                            op,
                            ids(Kind.TAG, values));
                case ENGAGEMENT -> engagement(key, op, values);
                case LINK -> link(op, values);
            };
        } catch (BadValue e) {
            return fail("values", def.label() + ": " + e.getMessage());
        }
    }

    private static String countProblem(Op op, List<String> values) {
        if (op.arity() == 1 && values.size() != 1) {
            return "enter a value";
        }
        if (op.arity() == 2 && values.size() != 2) {
            return "enter both values";
        }
        if (op.arity() == -1 && values.isEmpty()) {
            return "choose at least one";
        }
        if (values.size() > MAX_VALUES) {
            return "at most " + MAX_VALUES + " values";
        }
        return null;
    }

    private SqlPart text(SqlPart e, Op op, List<String> values) {
        String v = values.isEmpty() ? "" : values.get(0);
        if (v.length() > MAX_TEXT) {
            throw new BadValue("at most " + MAX_TEXT + " characters");
        }
        String lower = v.toLowerCase(Locale.ROOT);
        Builder b = new Builder();
        return switch (op) {
            case IS -> part(b.add("coalesce(lower(").add(e).add(") = ?, false)", lower));
            case IS_NOT -> part(b.add("lower(coalesce(").add(e).add(", '')) <> ?", lower));
            case CONTAINS -> like(b, e, "%" + escape(lower) + "%", false);
            case NOT_CONTAINS -> like(b, e, "%" + escape(lower) + "%", true);
            case STARTS_WITH -> like(b, e, escape(lower) + "%", false);
            case ENDS_WITH -> like(b, e, "%" + escape(lower), false);
            case IS_EMPTY -> part(b.add("coalesce(trim(").add(e).add("), '') = ''"));
            case IS_NOT_EMPTY -> part(b.add("coalesce(trim(").add(e).add("), '') <> ''"));
            default -> throw new BadValue("choose how to compare");
        };
    }

    private static SqlPart like(Builder b, SqlPart e, String pattern, boolean not) {
        if (not) {
            return part(b.add("lower(coalesce(").add(e).add(", '')) not like ? escape '\\'", pattern));
        }
        return part(b.add("coalesce(lower(").add(e).add(") like ? escape '\\', false)", pattern));
    }

    private SqlPart country(Op op, List<String> values) {
        List<String> codes = new ArrayList<>();
        for (String v : values) {
            if (!v.matches("[A-Za-z]{2}")) {
                throw new BadValue("countries are two-letter codes");
            }
            codes.add(v.toUpperCase(Locale.ROOT));
        }
        return switch (op) {
            case IN -> SqlPart.of("coalesce(upper(k.country) = any(?), false)", new TextArray(codes));
            case NOT_IN -> SqlPart.of("not coalesce(upper(k.country) = any(?), false)", new TextArray(codes));
            case IS_EMPTY -> SqlPart.of("coalesce(trim(k.country), '') = ''");
            case IS_NOT_EMPTY -> SqlPart.of("coalesce(trim(k.country), '') <> ''");
            default -> throw new BadValue("choose how to compare");
        };
    }

    private static SqlPart set(String column, Op op, List<String> values) {
        String sql = column + " = any(?)";
        return op == Op.NOT_IN
                ? SqlPart.of("not coalesce(" + sql + ", false)", new TextArray(values))
                : SqlPart.of("coalesce(" + sql + ", false)", new TextArray(values));
    }

    private static SqlPart owner(Op op, List<UUID> ids) {
        return op == Op.NOT_IN
                ? SqlPart.of("not (k.created_by = any(?))", new UuidArray(ids))
                : SqlPart.of("k.created_by = any(?)", new UuidArray(ids));
    }

    private SqlPart date(SqlPart e, Op op, List<String> values) {
        Builder b = new Builder();
        return switch (op) {
            case ON -> part(b.add("coalesce(").add(e).add(" = ?, false)", day(values.get(0))));
            case BEFORE -> part(b.add("coalesce(").add(e).add(" < ?, false)", day(values.get(0))));
            case AFTER -> part(b.add("coalesce(").add(e).add(" > ?, false)", day(values.get(0))));
            case BETWEEN -> {
                LocalDate from = day(values.get(0));
                LocalDate to = day(values.get(1));
                if (from.isAfter(to)) {
                    throw new BadValue("the first day must not be after the second");
                }
                yield part(b.add("coalesce(").add(e).add(" between ? and ?, false)", from, to));
            }
            case IN_LAST -> {
                int days = days(values.get(0));
                yield part(b.add("coalesce(")
                        .add(e)
                        .add(" > ? and ", today.minusDays(days))
                        .add(e)
                        .add(" <= ?, false)", today));
            }
            case MORE_THAN_AGO ->
                part(b.add("coalesce(").add(e).add(" < ?, false)", today.minusDays(days(values.get(0)))));
            case IS_EMPTY -> part(b.add("(").add(e).add(") is null"));
            case IS_NOT_EMPTY -> part(b.add("(").add(e).add(") is not null"));
            default -> throw new BadValue("choose how to compare");
        };
    }

    private SqlPart number(String key, Op op, List<String> values) {
        SqlPart e = SqlPart.of(
                "(case when jsonb_typeof(k.custom -> ?) = 'number' then cast(k.custom ->> ? as numeric) end)",
                key,
                key);
        Builder b = new Builder();
        return switch (op) {
            case EQ -> part(b.add("coalesce(").add(e).add(" = ?, false)", num(values.get(0))));
            case NEQ -> part(b.add(e).add(" is distinct from ?", num(values.get(0))));
            case GT -> part(b.add("coalesce(").add(e).add(" > ?, false)", num(values.get(0))));
            case GTE -> part(b.add("coalesce(").add(e).add(" >= ?, false)", num(values.get(0))));
            case LT -> part(b.add("coalesce(").add(e).add(" < ?, false)", num(values.get(0))));
            case LTE -> part(b.add("coalesce(").add(e).add(" <= ?, false)", num(values.get(0))));
            case BETWEEN -> {
                BigDecimal from = num(values.get(0));
                BigDecimal to = num(values.get(1));
                if (from.compareTo(to) > 0) {
                    throw new BadValue("the first number must not be larger than the second");
                }
                yield part(b.add("coalesce(").add(e).add(" between ? and ?, false)", from, to));
            }
            case IS_EMPTY -> part(b.add(e).add(" is null"));
            case IS_NOT_EMPTY -> part(b.add(e).add(" is not null"));
            default -> throw new BadValue("choose how to compare");
        };
    }

    private static SqlPart bool(String key, Op op) {
        return switch (op) {
            case IS_TRUE -> SqlPart.of("coalesce(k.custom -> ? = 'true'::jsonb, false)", key);
            case IS_FALSE -> SqlPart.of("coalesce(k.custom -> ? = 'false'::jsonb, false)", key);
            case IS_EMPTY -> SqlPart.of("(k.custom -> ?) is null", key);
            default -> throw new BadValue("choose how to compare");
        };
    }

    private SqlPart choice(FieldDef def, String key, Op op, List<String> values) {
        List<String> lower = new ArrayList<>();
        for (String v : values) {
            boolean offered = def.choices().stream().anyMatch(ch -> ch.equalsIgnoreCase(v));
            if (!offered && strict) {
                throw new BadValue("'" + v + "' is not one of its choices");
            }
            lower.add(v.toLowerCase(Locale.ROOT));
        }
        return switch (op) {
            case IN -> SqlPart.of("coalesce(lower(k.custom ->> ?) = any(?), false)", key, new TextArray(lower));
            case NOT_IN -> SqlPart.of("not coalesce(lower(k.custom ->> ?) = any(?), false)", key, new TextArray(lower));
            case IS_EMPTY -> SqlPart.of("coalesce(trim(k.custom ->> ?), '') = ''", key);
            case IS_NOT_EMPTY -> SqlPart.of("coalesce(trim(k.custom ->> ?), '') <> ''", key);
            default -> throw new BadValue("choose how to compare");
        };
    }

    /**
     * Campaigns sent, opened or clicked (T-04), from {@code contact_campaign}. "None of" these campaigns
     * counts only contacts who were sent at least one of them; "none of the last N" only contacts who were
     * sent at least one campaign.
     */
    private SqlPart engagement(String key, Op op, List<String> values) {
        String at = "e." + SegmentFields.ENGAGEMENT_COLUMNS.get(key);
        String sent = "select 1 from contact_campaign e where e.contact_id = k.id";
        return switch (op) {
            case IN ->
                SqlPart.of(
                        "exists (" + sent + " and e.campaign_id = any(?) and " + at + " is not null)",
                        new UuidArray(ids(Kind.ENGAGEMENT, values)));
            case NOT_IN -> {
                UuidArray chosen = new UuidArray(ids(Kind.ENGAGEMENT, values));
                yield SqlPart.of(
                        "(exists (" + sent + " and e.campaign_id = any(?)) and not exists (" + sent
                                + " and e.campaign_id = any(?) and " + at + " is not null))",
                        chosen,
                        chosen);
            }
            case IN_LAST -> SqlPart.of("exists (" + sent + " and " + at + " >= ?)", since(values.get(0)));
            case NOT_IN_LAST -> SqlPart.of("not exists (" + sent + " and " + at + " >= ?)", since(values.get(0)));
            case NONE_OF_LAST ->
                SqlPart.of(
                        "(exists (" + sent + ") and not exists (select 1 from (select " + at + " as at"
                                + " from contact_campaign e where e.contact_id = k.id order by e.sent_at desc, e.campaign_id"
                                + " limit ?) t where t.at is not null))",
                        campaigns(values.get(0)));
            case IS_NOT_EMPTY -> SqlPart.of("exists (" + sent + " and " + at + " is not null)");
            case IS_EMPTY -> SqlPart.of("not exists (" + sent + " and " + at + " is not null)");
            default -> throw new BadValue("choose how to compare");
        };
    }

    /** Links clicked in campaigns (T-04), compared without regard to case. */
    private static SqlPart link(Op op, List<String> values) {
        String v = values.get(0);
        if (v.length() > MAX_URL) {
            throw new BadValue("at most " + MAX_URL + " characters");
        }
        String lower = v.toLowerCase(Locale.ROOT);
        String clicked = "select 1 from contact_click l where l.contact_id = k.id and ";
        String like = "lower(l.url) like ? escape '\\'";
        return switch (op) {
            case CONTAINS -> SqlPart.of("exists (" + clicked + like + ")", "%" + escape(lower) + "%");
            case NOT_CONTAINS -> SqlPart.of("not exists (" + clicked + like + ")", "%" + escape(lower) + "%");
            case IS -> SqlPart.of("exists (" + clicked + "lower(l.url) = ?)", lower);
            default -> throw new BadValue("choose how to compare");
        };
    }

    private static SqlPart member(String exists, Op op, List<UUID> ids) {
        String sql = (op == Op.NOT_IN ? "not exists (" : "exists (") + exists + ")";
        return SqlPart.of(sql, new UuidArray(ids));
    }

    // ---- values

    private static SqlPart expr(FieldDef def, String key) {
        if (key.startsWith(SegmentFields.CUSTOM)) {
            return SqlPart.of("(k.custom ->> ?)", customKey(key));
        }
        return SqlPart.of(column(def.key()));
    }

    private static SqlPart dayExpr(String key) {
        if (key.startsWith(SegmentFields.CUSTOM)) {
            String k = customKey(key);
            return SqlPart.of(
                    "(case when k.custom ->> ? ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then cast(k.custom ->> ? as date) end)",
                    k, k);
        }
        return SqlPart.of(column(key));
    }

    private static String column(String key) {
        return SegmentFields.COLUMNS.get(key);
    }

    private static String customKey(String key) {
        return key.substring(SegmentFields.CUSTOM.length());
    }

    private static <E extends Enum<E>> List<String> names(FieldDef def, List<String> values, Class<E> type) {
        List<String> out = new ArrayList<>();
        for (String v : values) {
            String name = v.toUpperCase(Locale.ROOT);
            if (!def.choices().contains(name)) {
                throw new BadValue("'" + v + "' is not one of " + String.join(", ", def.choices()));
            }
            out.add(Enum.valueOf(type, name).name());
        }
        return out;
    }

    private List<UUID> ids(Kind kind, List<String> values) {
        Set<UUID> out = new LinkedHashSet<>();
        for (String v : values) {
            try {
                out.add(UUID.fromString(v));
            } catch (IllegalArgumentException e) {
                throw new BadValue("choose from the list");
            }
        }
        references.computeIfAbsent(kind, x -> new LinkedHashSet<>()).addAll(out);
        return List.copyOf(out);
    }

    private static LocalDate day(String v) {
        try {
            return LocalDate.parse(v);
        } catch (DateTimeParseException e) {
            throw new BadValue("dates are written yyyy-mm-dd");
        }
    }

    private static int days(String v) {
        try {
            int n = Integer.parseInt(v);
            if (n >= 1 && n <= MAX_DAYS) {
                return n;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new BadValue("enter a number of days from 1 to " + MAX_DAYS);
    }

    /** The first moment of the last N days (today included), in UTC. */
    private OffsetDateTime since(String v) {
        return today.minusDays(days(v) - 1L).atStartOfDay().atOffset(ZoneOffset.UTC);
    }

    private static int campaigns(String v) {
        try {
            int n = Integer.parseInt(v);
            if (n >= 1 && n <= MAX_CAMPAIGNS) {
                return n;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new BadValue("enter a number of campaigns from 1 to " + MAX_CAMPAIGNS);
    }

    private static BigDecimal num(String v) {
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            throw new BadValue("enter a number");
        }
    }

    private static Op op(String name) {
        if (name == null) {
            return null;
        }
        try {
            return Op.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String upper(String s) {
        return s == null ? null : s.trim().toUpperCase(Locale.ROOT);
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static SqlPart part(Builder b) {
        return new SqlPart(b.sql(), b.args());
    }

    private SqlPart fail(String field, String message) {
        if (strict) {
            throw new BusinessRuleException(
                    "INVALID_RULE",
                    message,
                    List.of(new ApiFieldError("definition." + field, "INVALID_RULE", message)));
        }
        problems.add(message);
        return SqlPart.of("false");
    }

    /** A value that does not fit the field. */
    private static final class BadValue extends RuntimeException {

        private static final long serialVersionUID = 1L;

        BadValue(String message) {
            super(message, null, false, false);
        }
    }
}
