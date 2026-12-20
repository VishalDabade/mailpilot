package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.contact.domain.SuppressionReason.Source;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.id.UuidV7;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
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
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The suppression list (A-02): addresses that never get marketing email, kept by lower-case address, and
 * the status of the contacts that have them kept in step. Putting an address on the list makes its live
 * contact BOUNCED, COMPLAINED or SUPPRESSED (with a status history row and a timeline entry); a contact
 * added, imported, edited or restored with a suppressed address gets that status too. Lifting an address
 * makes its contact UNSUBSCRIBED: someone must subscribe it again, with the person's consent.
 *
 * <p>Every method works on a set of addresses in a few statements and runs in the caller's transaction.
 */
@Service
public class Suppressions {

    /** The most addresses one call may name. */
    public static final int MAX_AT_ONCE = 1000;

    static final String STATUS_CHANGED = ContactService.STATUS_CHANGED;

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@.]{2,}$");
    private static final Set<String> LOCKED =
            Set.of(ContactStatus.BOUNCED.name(), ContactStatus.COMPLAINED.name(), ContactStatus.SUPPRESSED.name());

    private final JdbcTemplate jdbc;
    private final ActivityLog activity;
    private final Clock clock;

    public Suppressions(JdbcTemplate jdbc, ActivityLog activity, Clock clock) {
        this.jdbc = jdbc;
        this.activity = activity;
        this.clock = clock;
    }

    /** The address in lower case, or null when it is not an email address. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (email.startsWith("<") && email.endsWith(">")) {
            email = email.substring(1, email.length() - 1).trim();
        }
        return email.length() <= 254 && EMAIL.matcher(email).matches() ? email : null;
    }

    /**
     * @param added the addresses put on the list now
     * @param already of the others, how many were on it already
     * @param contactsChanged contacts whose status changed
     */
    public record AddOutcome(List<String> added, int already, int contactsChanged) {}

    /** Puts addresses (normalized) on the list; ones already on it keep their reason. */
    @Transactional(propagation = Propagation.MANDATORY)
    public AddOutcome add(Collection<String> emails, SuppressionReason reason, Source source, String note) {
        Set<String> wanted = new LinkedHashSet<>(emails);
        if (wanted.isEmpty()) {
            return new AddOutcome(List.of(), 0, 0);
        }
        Instant now = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        String name = ActorContext.currentName().orElse("Someone");
        String why = blankToNull(note);
        List<String> added = query(
                "insert into suppression (email, reason, source, note, created_at, created_by, created_by_name)"
                        + " select e, ?, ?, ?, ?, ?, ? from unnest(?) as e on conflict (email) do nothing"
                        + " returning email",
                (rs, i) -> rs.getString(1),
                reason.name(),
                source.name(),
                why,
                now,
                actor,
                name,
                new Text(wanted));
        events(added, "ADDED", reason, source, why, now, actor, name);
        int changed = enforce(added);
        return new AddOutcome(added, wanted.size() - added.size(), changed);
    }

    /**
     * @param lifted the addresses taken off the list
     * @param contactsChanged contacts made UNSUBSCRIBED
     */
    public record LiftOutcome(List<String> lifted, int contactsChanged) {}

    /** Takes addresses off the list; their contacts become UNSUBSCRIBED, never SUBSCRIBED. */
    @Transactional(propagation = Propagation.MANDATORY)
    public LiftOutcome lift(Collection<String> emails, String note) {
        Instant now = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        String name = ActorContext.currentName().orElse("Someone");
        String why = blankToNull(note);
        List<String> lifted = query(
                "delete from suppression where email = any(?) returning email",
                (rs, i) -> rs.getString(1),
                new Text(new LinkedHashSet<>(emails)));
        events(lifted, "LIFTED", null, null, why, now, actor, name);
        if (lifted.isEmpty()) {
            return new LiftOutcome(lifted, 0);
        }
        List<Change> freed = query(
                "with target as (select id, status as old from contact where deleted_at is null"
                        + " and lower(email) = any(?) and status in ('BOUNCED', 'COMPLAINED', 'SUPPRESSED')"
                        + " for update)"
                        + " update contact c set status = 'UNSUBSCRIBED', status_changed_at = ?, updated_at = ?,"
                        + " updated_by = ?, version = c.version + 1 from target t where c.id = t.id"
                        + " returning c.id, t.old, c.status",
                Change.MAPPER,
                new Text(lifted),
                now,
                now,
                actor);
        record(freed, "Taken off the suppression list" + (why == null ? "" : ": " + why), now, actor, name);
        return new LiftOutcome(lifted, freed.size());
    }

    /**
     * Gives the live contacts with these addresses (any case) the status their suppression calls for,
     * when they do not have it yet. Called after contacts are added, imported, edited or restored, and
     * after addresses are put on the list.
     *
     * @return how many contacts changed
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int enforce(Collection<String> emails) {
        if (emails.isEmpty()) {
            return 0;
        }
        Set<String> lower = new LinkedHashSet<>();
        emails.forEach(e -> lower.add(e.toLowerCase(Locale.ROOT)));
        Instant now = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        String name = ActorContext.currentName().orElse("Someone");
        List<Change> changed = query(
                "with target as (select c.id, c.status as old, case s.reason when 'HARD_BOUNCE' then 'BOUNCED'"
                        + " when 'COMPLAINT' then 'COMPLAINED' else 'SUPPRESSED' end as new, s.reason"
                        + " from contact c join suppression s on s.email = lower(c.email)"
                        + " where c.deleted_at is null and lower(c.email) = any(?) for update of c)"
                        + " update contact c set status = t.new, status_changed_at = ?, updated_at = ?,"
                        + " updated_by = ?, version = c.version + 1 from target t"
                        + " where c.id = t.id and c.status <> t.new returning c.id, t.old, c.status, t.reason",
                Change.MAPPER,
                new Text(lower),
                now,
                now,
                actor);
        Map<String, List<Change>> byReason = new LinkedHashMap<>();
        changed.forEach(c ->
                byReason.computeIfAbsent(c.reason(), r -> new ArrayList<>()).add(c));
        byReason.forEach((reason, list) -> record(
                list,
                "On the suppression list: " + SuppressionReason.valueOf(reason).label(),
                now,
                actor,
                name));
        return changed.size();
    }

    /**
     * Puts the addresses of some contacts on the list (from the contact page or a bulk action).
     *
     * @param owner the creator the caller's contacts are limited to, or null for all
     * @return contacts whose status changed, and those skipped (deleted, out of reach, or already so)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContactBulk.Outcome suppressContacts(
            Collection<UUID> ids, SuppressionReason reason, Source source, String note, UUID owner) {
        List<String> emails = query(
                "select lower(email) from contact where id = any(?) and deleted_at is null"
                        + " and (cast(? as uuid) is null or created_by = cast(? as uuid))",
                (rs, i) -> rs.getString(1),
                new Uuids(ids),
                owner,
                owner);
        AddOutcome added = add(emails, reason, source, note);
        int changed = added.contactsChanged() + enforce(emails);
        return new ContactBulk.Outcome(changed, ids.size() - changed);
    }

    /** Whether an address (any case) is on the list. */
    @Transactional(readOnly = true)
    public boolean isSuppressed(String email) {
        String lower = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
        return lower != null
                && Boolean.TRUE.equals(jdbc.queryForObject(
                        "select exists (select 1 from suppression where email = ?)", Boolean.class, lower));
    }

    // ---- writing history

    private record Change(UUID id, String from, String to, String reason) {
        static final RowMapper<Change> MAPPER = (rs, i) -> new Change(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getString(3),
                rs.getMetaData().getColumnCount() > 3 ? rs.getString(4) : null);
    }

    /** Status history rows and timeline entries for changed contacts, grouped by from and to. */
    private void record(List<Change> changes, String reason, Instant now, UUID actor, String name) {
        if (changes.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(
                "insert into contact_status_change (id, contact_id, from_status, to_status, reason, changed_at,"
                        + " changed_by, changed_by_name) values (?, ?, ?, ?, ?, ?, ?, ?)",
                changes,
                500,
                (ps, c) -> {
                    ps.setObject(1, UuidV7.generate());
                    ps.setObject(2, c.id());
                    ps.setString(3, c.from());
                    ps.setString(4, c.to());
                    ps.setString(5, reason);
                    ps.setTimestamp(6, Timestamp.from(now));
                    ps.setObject(7, actor);
                    ps.setString(8, name);
                });
        Map<String, List<UUID>> groups = new LinkedHashMap<>();
        changes.forEach(c -> groups.computeIfAbsent(c.from() + ">" + c.to(), k -> new ArrayList<>())
                .add(c.id()));
        groups.forEach((key, ids) -> {
            String[] fromTo = key.split(">");
            activity.recordMany(
                    SubjectType.CONTACT,
                    ids,
                    STATUS_CHANGED,
                    Map.of("from", fromTo[0], "to", fromTo[1], "reason", reason));
        });
    }

    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    private void events(
            List<String> emails,
            String action,
            SuppressionReason reason,
            Source source,
            String note,
            Instant now,
            UUID actor,
            String name) {
        if (emails.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(
                "insert into suppression_event (id, email, action, reason, source, note, occurred_at, actor_id,"
                        + " actor_name) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                emails,
                500,
                (ps, email) -> {
                    ps.setObject(1, UuidV7.generate());
                    ps.setString(2, email);
                    ps.setString(3, action);
                    ps.setString(4, reason == null ? null : reason.name());
                    ps.setString(5, source == null ? null : source.name());
                    ps.setString(6, note);
                    ps.setTimestamp(7, Timestamp.from(now));
                    ps.setObject(8, actor);
                    ps.setString(9, name);
                });
    }

    // ---- SQL helpers

    /** A text[] parameter. */
    private record Text(Collection<String> values) {}

    /** A uuid[] parameter. */
    private record Uuids(Collection<UUID> values) {}

    private <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
        return jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    bind(ps, args);
                    return ps;
                },
                mapper);
    }

    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof Text t) {
                Array array =
                        ps.getConnection().createArrayOf("text", t.values().toArray());
                ps.setArray(i + 1, array);
            } else if (a instanceof Uuids u) {
                Array array =
                        ps.getConnection().createArrayOf("uuid", u.values().toArray());
                ps.setArray(i + 1, array);
            } else if (a instanceof Instant t) {
                ps.setTimestamp(i + 1, Timestamp.from(t));
            } else if (a == null) {
                ps.setNull(i + 1, Types.OTHER);
            } else {
                ps.setObject(i + 1, a);
            }
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
