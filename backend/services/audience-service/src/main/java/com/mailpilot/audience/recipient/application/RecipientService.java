package com.mailpilot.audience.recipient.application;

import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.group.application.GroupService;
import com.mailpilot.audience.group.application.GroupViews.GroupView;
import com.mailpilot.audience.list.application.ListService;
import com.mailpilot.audience.list.application.ListViews.ListView;
import com.mailpilot.audience.recipient.application.RecipientViews.Chosen;
import com.mailpilot.audience.recipient.application.RecipientViews.Recipient;
import com.mailpilot.audience.recipient.application.RecipientViews.RecipientCount;
import com.mailpilot.audience.recipient.application.RecipientViews.Selection;
import com.mailpilot.audience.segment.application.SegmentService;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentUse;
import com.mailpilot.audience.segment.application.SqlParts;
import com.mailpilot.audience.segment.application.SqlParts.Builder;
import com.mailpilot.audience.segment.application.SqlParts.NullableUuid;
import com.mailpilot.audience.segment.application.SqlParts.UuidArray;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who receives an email sent to some lists, groups and segments (module.md 6 and 7): every live contact of
 * the chosen ones, once, less those of the excluded ones, and only when
 * subscribed and not on the suppression list. Unsubscribed, unconfirmed (double opt-in), bounced, complained
 * and suppressed contacts never receive. Campaigns use the same rules when they send, so the count shown is who gets the email.
 */
@Service
public class RecipientService {

    /** The most lists and groups one selection may name, chosen and excluded each. */
    public static final int MAX_CHOSEN = 20;

    static final String CONTACT_VIEW = "audience.contact.view";
    static final String LIST_VIEW = "audience.list.view";
    static final String GROUP_VIEW = "audience.group.view";
    static final String SEGMENT_VIEW = "audience.segment.view";

    /** Subscribed contacts on the suppression list count as suppressed. */
    private static final String LIVE = " live as (select c.contact_id, case when k.status = 'SUBSCRIBED' and"
            + " exists (select 1 from suppression s where s.email = lower(k.email)) then 'SUPPRESSED' else k.status"
            + " end as status from chosen c join contact k on k.id = c.contact_id"
            + " where k.deleted_at is null and (cast(? as uuid) is null or k.created_by = cast(? as uuid)))";

    private final JdbcTemplate jdbc;
    private final ListService lists;
    private final GroupService groups;
    private final SegmentService segments;

    public RecipientService(JdbcTemplate jdbc, ListService lists, GroupService groups, SegmentService segments) {
        this.jdbc = jdbc;
        this.lists = lists;
        this.groups = groups;
        this.segments = segments;
    }

    /** How many will receive, and why the others will not. */
    @Transactional(readOnly = true)
    public RecipientCount count(Selection s) {
        Checked c = check(s);
        UUID owner = owner();
        Builder b = new Builder().add("with chosen as (");
        b.add("select m.contact_id from list_member m where m.list_id = any(?)", new UuidArray(s.lists()));
        b.add(
                " union all select m.contact_id from group_member m where m.group_id = any(?)",
                new UuidArray(s.groups()));
        for (SegmentUse u : c.segments()) {
            b.add(" union all select k.id from contact k where k.deleted_at is null and ")
                    .add(u.predicate());
        }
        b.add("), left_out as (");
        b.add("select m.contact_id from list_member m where m.list_id = any(?)", new UuidArray(s.excludeLists()));
        b.add(
                " union select m.contact_id from group_member m where m.group_id = any(?)",
                new UuidArray(s.excludeGroups()));
        for (SegmentUse u : c.excludedSegments()) {
            b.add(" union select k.id from contact k where k.deleted_at is null and ")
                    .add(u.predicate());
        }
        b.add("),").add(LIVE, new NullableUuid(owner), new NullableUuid(owner));
        b.add(" select (select count(*) from live) as memberships, count(*) as unique_contacts,"
                + " count(*) filter (where o.contact_id is not null) as excluded,"
                + statusColumns()
                + ", count(distinct u.email) filter (where o.contact_id is null and u.status = 'SUBSCRIBED')"
                + " as addresses"
                + " from (select distinct l.contact_id, l.status, lower(k.email) as email from live l"
                + " join contact k on k.id = l.contact_id) u"
                + " left join left_out o on o.contact_id = u.contact_id");
        return jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(b.sql());
                    SqlParts.bind(ps, b.args());
                    return ps;
                },
                rs -> {
                    rs.next();
                    long memberships = rs.getLong("memberships");
                    long unique = rs.getLong("unique_contacts");
                    Map<String, Long> notSubscribed = new LinkedHashMap<>();
                    for (ContactStatus st : ContactStatus.values()) {
                        if (st != ContactStatus.SUBSCRIBED) {
                            notSubscribed.put(st.name(), rs.getLong(st.name().toLowerCase(Locale.ROOT)));
                        }
                    }
                    // several people may each have a contact with one address: it receives once
                    long subscribed = rs.getLong("subscribed");
                    long addresses = rs.getLong("addresses");
                    return new RecipientCount(
                            c.chosen(),
                            c.excluded(),
                            memberships,
                            memberships - unique + (subscribed - addresses),
                            unique,
                            rs.getLong("excluded"),
                            notSubscribed,
                            addresses);
                });
    }

    /** The contacts who will receive, by email address; {@code q} searches name, email and company. */
    @Transactional(readOnly = true)
    public Page<Recipient> preview(Selection s, String q, int page, int size) {
        Checked c = check(s);
        UUID owner = owner();
        String like = q == null || q.isBlank() ? null : "%" + escape(q.trim().toLowerCase(Locale.ROOT)) + "%";
        Builder where = eligible(s, c, owner);
        if (like != null) {
            where.add(" and k.search_text like ? escape '\\'", like);
        }
        Long total = jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement("select count(distinct lower(k.email))" + where.sql());
                    SqlParts.bind(ps, where.args());
                    return ps;
                },
                rs -> rs.next() ? rs.getLong(1) : 0L);
        List<Object> args = new ArrayList<>(where.args());
        args.add(size);
        args.add((long) page * size);
        List<Recipient> rows = jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(
                            "select * from (select distinct on (lower(k.email)) k.id, k.email, k.first_name,"
                                    + " k.last_name, k.company, k.owner_name"
                                    + where.sql()
                                    + " order by lower(k.email), k.id) k order by k.email, k.id limit ? offset ?");
                    SqlParts.bind(ps, args);
                    return ps;
                },
                (rs, i) -> new Recipient(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("first_name"),
                        rs.getString("last_name"),
                        rs.getString("company"),
                        rs.getString("owner_name")));
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    /**
     * The contacts who receive: subscribed, not suppressed, in what was chosen and not in what was left out.
     * Callers keep one contact per address (the first by id): several people may each have a contact with one
     * address, and it receives once.
     */
    private static Builder eligible(Selection s, Checked c, UUID owner) {
        Builder where = new Builder()
                .add(" from contact k where k.deleted_at is null and k.status = 'SUBSCRIBED'")
                .add(
                        " and (cast(? as uuid) is null or k.created_by = cast(? as uuid))",
                        new NullableUuid(owner),
                        new NullableUuid(owner))
                .add(" and not exists (select 1 from suppression s where s.email = lower(k.email))")
                .add(
                        " and (exists (select 1 from list_member m where m.contact_id = k.id and m.list_id = any(?))",
                        new UuidArray(s.lists()))
                .add(
                        " or exists (select 1 from group_member m where m.contact_id = k.id and m.group_id = any(?))",
                        new UuidArray(s.groups()));
        for (SegmentUse u : c.segments()) {
            where.add(" or (").add(u.predicate()).add(")");
        }
        where.add(")")
                .add(
                        " and not exists (select 1 from list_member m where m.contact_id = k.id and m.list_id = any(?))",
                        new UuidArray(s.excludeLists()))
                .add(
                        " and not exists (select 1 from group_member m where m.contact_id = k.id and m.group_id = any(?))",
                        new UuidArray(s.excludeGroups()));
        for (SegmentUse u : c.excludedSegments()) {
            where.add(" and not (").add(u.predicate()).add(")");
        }
        return where;
    }

    /**
     * Checks a selection for sending (D-04) in a transaction of its own, so a selection that no longer works
     * (a list deleted, a group made inactive) fails here without spoiling the caller's transaction.
     */
    @Transactional(readOnly = true, propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void checkForSending(Selection s) {
        check(s, true);
    }

    /**
     * Every contact who receives, in batches of ids (for sending, D-04). Without a signed-in user: the
     * selection was checked when the campaign was made. {@code owner}: only that person's contacts (OWN
     * scope), or null for all.
     */
    @Transactional(readOnly = true)
    public void forEachRecipient(Selection s, UUID owner, int size, java.util.function.Consumer<List<UUID>> batch) {
        Checked c = check(s, true);
        Builder where = eligible(s, c, owner);
        UUID after = new UUID(0L, 0L);
        while (true) {
            List<Object> args = new ArrayList<>(where.args());
            args.add(after);
            args.add(size);
            List<UUID> ids = jdbc.query(
                    con -> {
                        PreparedStatement ps = con.prepareStatement(
                                "select x.id from (select distinct on (lower(k.email)) k.id" + where.sql()
                                        + " order by lower(k.email), k.id) x where x.id > ? order by x.id limit ?");
                        SqlParts.bind(ps, args);
                        return ps;
                    },
                    (rs, i) -> rs.getObject(1, UUID.class));
            if (ids.isEmpty()) {
                return;
            }
            batch.accept(ids);
            if (ids.size() < size) {
                return;
            }
            after = ids.get(ids.size() - 1);
        }
    }

    // ---- checks

    /** What was chosen and left out, by name, with the segments ready to use. */
    private record Checked(
            List<Chosen> chosen, List<Chosen> excluded, List<SegmentUse> segments, List<SegmentUse> excludedSegments) {}

    /** Refuses an empty or contradictory selection, and lists, groups or segments out of reach. */
    private Checked check(Selection s) {
        return check(s, false);
    }

    /** {@code system}: no signed-in user; the permissions were checked when the selection was saved. */
    private Checked check(Selection s, boolean system) {
        if (s.lists().isEmpty() && s.groups().isEmpty() && s.segments().isEmpty()) {
            throw new BusinessRuleException("NOTHING_CHOSEN", "Choose at least one list, group or segment to send to");
        }
        if (Stream.of(s.lists(), s.groups(), s.excludeLists(), s.excludeGroups(), s.segments(), s.excludeSegments())
                .anyMatch(l -> l.size() > MAX_CHOSEN)) {
            throw new BusinessRuleException(
                    "TOO_MANY_CHOSEN",
                    "Choose at most " + MAX_CHOSEN + " lists, " + MAX_CHOSEN + " groups and " + MAX_CHOSEN
                            + " segments");
        }
        if (overlap(s.lists(), s.excludeLists())
                || overlap(s.groups(), s.excludeGroups())
                || overlap(s.segments(), s.excludeSegments())) {
            throw new BusinessRuleException(
                    "CHOSEN_AND_EXCLUDED", "A list, group or segment cannot be both chosen and left out");
        }
        if (!system && (!s.lists().isEmpty() || !s.excludeLists().isEmpty())) {
            require(LIST_VIEW, "Seeing lists is needed to send to lists");
        }
        if (!system && (!s.groups().isEmpty() || !s.excludeGroups().isEmpty())) {
            require(GROUP_VIEW, "Seeing groups is needed to send to groups");
        }
        if (!system && (!s.segments().isEmpty() || !s.excludeSegments().isEmpty())) {
            require(SEGMENT_VIEW, "Seeing segments is needed to send to segments");
        }
        List<Chosen> chosen = new ArrayList<>();
        List<Chosen> excluded = new ArrayList<>();
        s.lists().stream().distinct().forEach(id -> chosen.add(list(id)));
        s.groups().stream().distinct().forEach(id -> {
            GroupView g = groups.get(id);
            if (!"ACTIVE".equals(g.status())) {
                throw new BusinessRuleException(
                        "GROUP_INACTIVE", "The group " + g.name() + " is inactive; make it active to send to it");
            }
            chosen.add(new Chosen(g.id(), "GROUP", g.name(), g.contacts()));
        });
        List<SegmentUse> chosenSegments =
                s.segments().stream().distinct().map(segments::use).toList();
        chosenSegments.forEach(u -> chosen.add(new Chosen(u.id(), "SEGMENT", u.name(), u.contacts())));
        s.excludeLists().stream().distinct().forEach(id -> excluded.add(list(id)));
        s.excludeGroups().stream().distinct().forEach(id -> {
            GroupView g = groups.get(id);
            excluded.add(new Chosen(g.id(), "GROUP", g.name(), g.contacts()));
        });
        List<SegmentUse> excludedSegments =
                s.excludeSegments().stream().distinct().map(segments::use).toList();
        excludedSegments.forEach(u -> excluded.add(new Chosen(u.id(), "SEGMENT", u.name(), u.contacts())));
        return new Checked(chosen, excluded, chosenSegments, excludedSegments);
    }

    private Chosen list(UUID id) {
        ListView l = lists.get(id);
        return new Chosen(l.id(), "LIST", l.name(), l.contacts());
    }

    private static boolean overlap(Collection<UUID> a, Collection<UUID> b) {
        Set<UUID> seen = new HashSet<>(a);
        return b.stream().anyMatch(seen::contains);
    }

    private static void require(String permission, String why) {
        if (!MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission(permission))
                .orElse(false)) {
            throw new PermissionDeniedException(why);
        }
    }

    /** The creator the caller's contacts are limited to (OWN scope), or null for every contact. */
    private static UUID owner() {
        Optional<UUID> me = MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(CONTACT_VIEW))
                .map(MailPilotPrincipal::userId);
        return me.orElse(null);
    }

    private static String statusColumns() {
        StringBuilder sb = new StringBuilder();
        ContactStatus[] all = ContactStatus.values();
        for (int i = 0; i < all.length; i++) {
            String name = all[i].name();
            sb.append(" count(*) filter (where o.contact_id is null and u.status = '")
                    .append(name)
                    .append("') as ")
                    .append(name.toLowerCase(Locale.ROOT))
                    .append(i < all.length - 1 ? "," : "");
        }
        return sb.toString();
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
