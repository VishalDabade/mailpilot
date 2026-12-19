package com.mailpilot.audience.segment.application;

import com.mailpilot.audience.contact.domain.ContactSource;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.field.domain.CustomField;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * What segment conditions can look at, and how each may compare. The screens build their rule editor from
 * {@link #all}, so the editor and the checks here always agree.
 */
public final class SegmentFields {

    /** Prefix of custom field keys: {@code custom.<key>}. */
    public static final String CUSTOM = "custom.";

    private SegmentFields() {}

    /** The kind of value a field holds, which decides the comparisons it offers. */
    public enum Kind {
        TEXT,
        /** Two-letter country code. */
        COUNTRY,
        STATUS,
        SOURCE,
        /** The team member who owns the contact. */
        OWNER,
        /** A moment, compared by its day (UTC). */
        DATE,
        /** A day. */
        DAY,
        NUMBER,
        BOOLEAN,
        CHOICE,
        LIST,
        GROUP,
        TAG,
        /** Campaigns sent to, opened or clicked by the contact (T-04); values are campaign ids. */
        ENGAGEMENT,
        /** The links the contact clicked in campaigns (T-04). */
        LINK
    }

    /** A comparison, and how many values it takes (-1: one or more). */
    public enum Op {
        IS(1),
        IS_NOT(1),
        CONTAINS(1),
        NOT_CONTAINS(1),
        STARTS_WITH(1),
        ENDS_WITH(1),
        IN(-1),
        NOT_IN(-1),
        EQ(1),
        NEQ(1),
        GT(1),
        GTE(1),
        LT(1),
        LTE(1),
        BETWEEN(2),
        ON(1),
        BEFORE(1),
        AFTER(1),
        /** Within the last N days, today included. */
        IN_LAST(1),
        /** More than N days ago. */
        MORE_THAN_AGO(1),
        /** Engagement: not within the last N days, today included. */
        NOT_IN_LAST(1),
        /** Engagement: none of the last N campaigns sent to the contact (at least one was sent). */
        NONE_OF_LAST(1),
        IS_TRUE(0),
        IS_FALSE(0),
        IS_EMPTY(0),
        IS_NOT_EMPTY(0);

        private final int arity;

        Op(int arity) {
            this.arity = arity;
        }

        public int arity() {
            return arity;
        }
    }

    /**
     * One field a condition can look at.
     *
     * @param key the condition's {@code field}
     * @param category where the editor shows it: Contact, Location, Dates, Membership, Engagement or Custom
     *     fields
     * @param choices the values offered, for status, source and choice fields
     */
    public record FieldDef(String key, String label, String category, Kind kind, List<Op> ops, List<String> choices) {}

    private static final List<Op> TEXT = List.of(
            Op.IS, Op.IS_NOT, Op.CONTAINS, Op.NOT_CONTAINS, Op.STARTS_WITH, Op.ENDS_WITH, Op.IS_EMPTY, Op.IS_NOT_EMPTY);
    private static final List<Op> TEXT_SET =
            List.of(Op.IS, Op.IS_NOT, Op.CONTAINS, Op.NOT_CONTAINS, Op.STARTS_WITH, Op.ENDS_WITH);
    private static final List<Op> SET = List.of(Op.IN, Op.NOT_IN);
    private static final List<Op> SET_OR_EMPTY = List.of(Op.IN, Op.NOT_IN, Op.IS_EMPTY, Op.IS_NOT_EMPTY);
    private static final List<Op> DATE = List.of(Op.ON, Op.BEFORE, Op.AFTER, Op.BETWEEN, Op.IN_LAST, Op.MORE_THAN_AGO);
    private static final List<Op> DATE_OR_EMPTY =
            List.of(Op.ON, Op.BEFORE, Op.AFTER, Op.BETWEEN, Op.IN_LAST, Op.MORE_THAN_AGO, Op.IS_EMPTY, Op.IS_NOT_EMPTY);
    private static final List<Op> NUMBER =
            List.of(Op.EQ, Op.NEQ, Op.GT, Op.GTE, Op.LT, Op.LTE, Op.BETWEEN, Op.IS_EMPTY, Op.IS_NOT_EMPTY);
    private static final List<Op> BOOLEAN = List.of(Op.IS_TRUE, Op.IS_FALSE, Op.IS_EMPTY);
    private static final List<Op> SENT = List.of(Op.IN, Op.IN_LAST, Op.NOT_IN_LAST, Op.IS_NOT_EMPTY, Op.IS_EMPTY);
    private static final List<Op> ENGAGED =
            List.of(Op.IN, Op.NOT_IN, Op.IN_LAST, Op.NOT_IN_LAST, Op.NONE_OF_LAST, Op.IS_NOT_EMPTY, Op.IS_EMPTY);
    private static final List<Op> LINK = List.of(Op.CONTAINS, Op.IS, Op.NOT_CONTAINS);

    private static final List<FieldDef> STANDARD = List.of(
            f("email", "Email", "Contact", Kind.TEXT, TEXT_SET),
            f("firstName", "First name", "Contact", Kind.TEXT, TEXT),
            f("lastName", "Last name", "Contact", Kind.TEXT, TEXT),
            f("phone", "Phone", "Contact", Kind.TEXT, TEXT),
            f("company", "Company", "Contact", Kind.TEXT, TEXT),
            f("jobTitle", "Job title", "Contact", Kind.TEXT, TEXT),
            new FieldDef("status", "Status", "Contact", Kind.STATUS, SET, names(ContactStatus.values())),
            new FieldDef("source", "Source", "Contact", Kind.SOURCE, SET, names(ContactSource.values())),
            f("owner", "Owner", "Contact", Kind.OWNER, SET),
            f("country", "Country", "Location", Kind.COUNTRY, SET_OR_EMPTY),
            f("state", "State or region", "Location", Kind.TEXT, TEXT),
            f("city", "City", "Location", Kind.TEXT, TEXT),
            f("createdAt", "Added", "Dates", Kind.DATE, DATE),
            f("updatedAt", "Last changed", "Dates", Kind.DATE, DATE),
            f("statusChangedAt", "Status changed", "Dates", Kind.DATE, DATE),
            f("consentAt", "Consent given", "Dates", Kind.DATE, DATE_OR_EMPTY),
            f("dateOfBirth", "Date of birth", "Dates", Kind.DAY, DATE_OR_EMPTY),
            f("list", "Lists", "Membership", Kind.LIST, SET),
            f("group", "Groups", "Membership", Kind.GROUP, SET),
            f("tag", "Tags", "Membership", Kind.TAG, SET),
            f("emailSent", "Was sent", "Engagement", Kind.ENGAGEMENT, SENT),
            f("emailOpened", "Opened", "Engagement", Kind.ENGAGEMENT, ENGAGED),
            f("emailClicked", "Clicked", "Engagement", Kind.ENGAGEMENT, ENGAGED),
            f("linkClicked", "Link clicked", "Engagement", Kind.LINK, LINK));

    /** The moment each engagement field looks at, in {@code contact_campaign}. */
    static final Map<String, String> ENGAGEMENT_COLUMNS =
            Map.of("emailSent", "sent_at", "emailOpened", "opened_at", "emailClicked", "clicked_at");

    /** The column of each standard field (contacts are aliased {@code k}). */
    static final Map<String, String> COLUMNS = Map.ofEntries(
            Map.entry("email", "k.email"),
            Map.entry("firstName", "k.first_name"),
            Map.entry("lastName", "k.last_name"),
            Map.entry("phone", "k.phone"),
            Map.entry("company", "k.company"),
            Map.entry("jobTitle", "k.job_title"),
            Map.entry("status", "k.status"),
            Map.entry("source", "k.source"),
            Map.entry("owner", "k.created_by"),
            Map.entry("country", "k.country"),
            Map.entry("state", "k.state"),
            Map.entry("city", "k.city"),
            Map.entry("createdAt", "k.created_at"),
            Map.entry("updatedAt", "k.updated_at"),
            Map.entry("statusChangedAt", "k.status_changed_at"),
            Map.entry("consentAt", "k.consent_at"),
            Map.entry("dateOfBirth", "k.date_of_birth"));

    /** The standard fields, then the custom ones in their order. */
    public static List<FieldDef> all(List<CustomField> custom) {
        List<FieldDef> out = new ArrayList<>(STANDARD);
        custom.forEach(c -> out.add(custom(c)));
        return out;
    }

    static FieldDef standard(String key) {
        return STANDARD.stream().filter(f -> f.key().equals(key)).findFirst().orElse(null);
    }

    static FieldDef custom(CustomField c) {
        String key = CUSTOM + c.getKey();
        String category = "Custom fields";
        return switch (c.getType()) {
            case TEXT -> new FieldDef(key, c.getLabel(), category, Kind.TEXT, TEXT, List.of());
            case NUMBER -> new FieldDef(key, c.getLabel(), category, Kind.NUMBER, NUMBER, List.of());
            case DATE -> new FieldDef(key, c.getLabel(), category, Kind.DAY, DATE_OR_EMPTY, List.of());
            case BOOLEAN -> new FieldDef(key, c.getLabel(), category, Kind.BOOLEAN, BOOLEAN, List.of());
            case CHOICE -> new FieldDef(key, c.getLabel(), category, Kind.CHOICE, SET_OR_EMPTY, c.getChoices());
        };
    }

    private static FieldDef f(String key, String label, String category, Kind kind, List<Op> ops) {
        return new FieldDef(key, label, category, kind, ops, List.of());
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
