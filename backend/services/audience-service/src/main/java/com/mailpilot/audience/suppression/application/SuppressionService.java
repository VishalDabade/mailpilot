package com.mailpilot.audience.suppression.application;

import com.mailpilot.audience.contact.application.ContactBulk.Outcome;
import com.mailpilot.audience.contact.application.ContactService;
import com.mailpilot.audience.contact.application.Suppressions;
import com.mailpilot.audience.contact.application.Suppressions.AddOutcome;
import com.mailpilot.audience.contact.application.Suppressions.LiftOutcome;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.contact.domain.SuppressionReason.Source;
import com.mailpilot.audience.suppression.application.SuppressionViews.AddResult;
import com.mailpilot.audience.suppression.application.SuppressionViews.LiftResult;
import com.mailpilot.audience.suppression.application.SuppressionViews.SuppressionEventView;
import com.mailpilot.audience.suppression.application.SuppressionViews.SuppressionRow;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The suppression list page (module.md 18): addresses that never get marketing email, searched and
 * filtered; adding and lifting addresses by hand; each address's history; export; suppressing one
 * contact. The list and contact statuses are kept in step by {@link Suppressions}.
 */
@Service
public class SuppressionService {

    /** Sortable columns, by API name. */
    private static final Map<String, String> SORTS =
            Map.of("email", "email", "createdAt", "created_at", "reason", "reason");

    private static final RowMapper<SuppressionRow> ROW = (rs, i) -> new SuppressionRow(
            rs.getString("email"),
            rs.getString("reason"),
            rs.getString("source"),
            rs.getString("note"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getObject("created_by", UUID.class),
            rs.getString("created_by_name"));

    private final JdbcTemplate jdbc;
    private final Suppressions suppressions;
    private final ContactService contacts;
    private final AuditEventPublisher audit;
    private final Clock clock;

    public SuppressionService(
            JdbcTemplate jdbc,
            Suppressions suppressions,
            ContactService contacts,
            AuditEventPublisher audit,
            Clock clock) {
        this.jdbc = jdbc;
        this.suppressions = suppressions;
        this.contacts = contacts;
        this.audit = audit;
        this.clock = clock;
    }

    // ---- reading

    /** Page by page; {@code q} searches the address; filters on reason and source. */
    @Transactional(readOnly = true)
    public Page<SuppressionRow> list(PageQuery query) {
        List<Object> args = new ArrayList<>();
        String where = where(query, args);
        Long total = jdbc.queryForObject("select count(*) from suppression" + where, Long.class, args.toArray());
        StringBuilder order = new StringBuilder();
        for (Sort.Order o : query.sort()) {
            String column = SORTS.get(o.getProperty());
            if (column != null) {
                order.append(order.isEmpty() ? " order by " : ", ")
                        .append(column)
                        .append(o.isAscending() ? " asc" : " desc");
            }
        }
        order.append(order.isEmpty() ? " order by created_at desc, email" : ", email");
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(query.size());
        pageArgs.add((long) query.page() * query.size());
        List<SuppressionRow> rows =
                jdbc.query("select * from suppression" + where + order + " limit ? offset ?", ROW, pageArgs.toArray());
        return new PageImpl<>(rows, query.toPageable(), total == null ? 0 : total);
    }

    /** Everything that happened to one address, newest first. */
    @Transactional(readOnly = true)
    public List<SuppressionEventView> history(String email) {
        String lower = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return jdbc.query(
                "select * from suppression_event where email = ? order by occurred_at desc, id desc limit 200",
                (rs, i) -> new SuppressionEventView(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("action"),
                        rs.getString("reason"),
                        rs.getString("source"),
                        rs.getString("note"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("actor_name")),
                lower);
    }

    /** The whole list (or what the filters find) as CSV, written as it is read. */
    @Transactional(readOnly = true)
    public void export(PageQuery query, Writer out) {
        List<Object> args = new ArrayList<>();
        String where = where(query, args);
        try {
            out.write("﻿Email,Reason,Added by way of,Note,Added,Added by\r\n");
            jdbc.query(
                    con -> {
                        var ps = con.prepareStatement(
                                "select * from suppression" + where + " order by created_at desc, email");
                        ps.setFetchSize(1000);
                        for (int i = 0; i < args.size(); i++) {
                            ps.setObject(i + 1, args.get(i));
                        }
                        return ps;
                    },
                    rs -> {
                        try {
                            out.write(csv(rs.getString("email")) + ","
                                    + csv(SuppressionReason.valueOf(rs.getString("reason"))
                                            .label()) + ","
                                    + csv(rs.getString("source")) + ","
                                    + csv(rs.getString("note")) + ","
                                    + rs.getTimestamp("created_at").toInstant() + ","
                                    + csv(rs.getString("created_by_name")) + "\r\n");
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- changing

    /** Puts up to 1,000 addresses on the list by hand; ones that are not addresses are returned. */
    @Transactional
    public AddResult add(List<String> emails, String reason, String note) {
        SuppressionReason why = reason(reason);
        Set<String> valid = new LinkedHashSet<>();
        List<String> invalid = new ArrayList<>();
        for (String raw : emails == null ? List.<String>of() : emails) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String email = Suppressions.normalize(raw);
            if (email == null) {
                invalid.add(raw.trim().length() > 254 ? raw.trim().substring(0, 254) : raw.trim());
            } else {
                valid.add(email);
            }
        }
        if (valid.isEmpty() && invalid.isEmpty()) {
            throw rule("NO_ADDRESSES", "emails", "Enter at least one email address");
        }
        if (valid.size() > Suppressions.MAX_AT_ONCE) {
            throw rule("TOO_MANY_ADDRESSES", "emails", "At most 1000 addresses at a time; import a file for more");
        }
        AddOutcome o = suppressions.add(valid, why, Source.MANUAL, note);
        if (!o.added().isEmpty()) {
            publish(AuditAction.CREATE, o.added(), why.label(), note);
        }
        return new AddResult(o.added().size(), o.already(), invalid, o.contactsChanged());
    }

    /** Takes up to 1,000 addresses off the list, with a reason; their contacts become unsubscribed. */
    @Transactional
    public LiftResult lift(List<String> emails, String note) {
        if (note == null || note.isBlank()) {
            throw rule("REASON_REQUIRED", "reason", "Say why the address may get email again");
        }
        Set<String> lower = new LinkedHashSet<>();
        for (String raw : emails == null ? List.<String>of() : emails) {
            if (raw != null && !raw.isBlank()) {
                lower.add(raw.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (lower.isEmpty()) {
            throw rule("NO_ADDRESSES", "emails", "Choose at least one address");
        }
        if (lower.size() > Suppressions.MAX_AT_ONCE) {
            throw rule("TOO_MANY_ADDRESSES", "emails", "At most 1000 addresses at a time");
        }
        LiftOutcome o = suppressions.lift(lower, note.trim());
        if (!o.lifted().isEmpty()) {
            publish(AuditAction.DELETE, o.lifted(), null, note.trim());
        }
        return new LiftResult(o.lifted().size(), lower.size() - o.lifted().size(), o.contactsChanged());
    }

    /** Puts one contact's address on the list (the contact page); the caller must be able to see it. */
    @Transactional
    public AddResult suppressContact(UUID contactId, String reason, String note) {
        SuppressionReason why = reason(reason);
        String email = contacts.get(contactId).email().toLowerCase(Locale.ROOT);
        boolean already = suppressions.isSuppressed(email);
        Outcome o = suppressions.suppressContacts(List.of(contactId), why, Source.CONTACT, note, null);
        if (!already) {
            publish(AuditAction.CREATE, List.of(email), why.label(), note);
        }
        return new AddResult(already ? 0 : 1, already ? 1 : 0, List.of(), o.changed());
    }

    // ---- helpers

    private static String where(PageQuery query, List<Object> args) {
        List<String> parts = new ArrayList<>();
        query.search().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(text -> {
            parts.add("email like ? escape '\\'");
            args.add("%" + escape(text.toLowerCase(Locale.ROOT)) + "%");
        });
        for (FilterCriterion f : query.filters()) {
            String column =
                    switch (f.field()) {
                        case "reason" -> "reason";
                        case "source" -> "source";
                        default -> null;
                    };
            if (column != null && !f.values().isEmpty()) {
                parts.add(column + " = any(?)");
                args.add(f.values().stream()
                        .map(v -> v.trim().toUpperCase(Locale.ROOT))
                        .toArray(String[]::new));
            }
        }
        return parts.isEmpty() ? "" : " where " + String.join(" and ", parts);
    }

    static SuppressionReason reason(String raw) {
        if (raw == null || raw.isBlank()) {
            return SuppressionReason.MANUAL;
        }
        try {
            return SuppressionReason.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_REASON", "reason", "Choose hard bounce, spam complaint, invalid address or manual");
        }
    }

    /** One audit event for the addresses changed together (the first 20 are named). */
    private void publish(AuditAction action, Collection<String> emails, String reason, String note) {
        Map<String, FieldChange> changes = new LinkedHashMap<>();
        List<String> named = emails.stream().limit(20).toList();
        changes.put(
                "addresses",
                new FieldChange(
                        null,
                        String.join(", ", named)
                                + (emails.size() > named.size()
                                        ? " and " + (emails.size() - named.size()) + " more"
                                        : "")));
        changes.put("count", new FieldChange(null, emails.size()));
        if (reason != null) {
            changes.put("reason", new FieldChange(null, reason));
        }
        if (note != null && !note.isBlank()) {
            changes.put("note", new FieldChange(null, note.trim()));
        }
        UUID actor = ActorContext.currentOrSystem();
        audit.publish(new AuditEvent(
                UuidV7.generate(),
                action,
                "Suppression",
                named.size() == 1 ? named.get(0) : "list",
                actor,
                TraceIds.current(),
                Instant.now(clock),
                changes,
                MailPilotSecurity.currentUser().map(u -> u.name()).orElse(null)));
    }

    static String csv(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")
                ? "\"" + v.replace("\"", "\"\"") + "\""
                : v;
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }

    static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
