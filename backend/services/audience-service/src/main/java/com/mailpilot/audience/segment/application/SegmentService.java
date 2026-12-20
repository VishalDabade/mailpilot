package com.mailpilot.audience.segment.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.segment.application.SegmentFields.FieldDef;
import com.mailpilot.audience.segment.application.SegmentFields.Kind;
import com.mailpilot.audience.segment.application.SegmentViews.CampaignOption;
import com.mailpilot.audience.segment.application.SegmentViews.Preview;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentContact;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentCount;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentOption;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentRow;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentUse;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentView;
import com.mailpilot.audience.segment.application.SqlParts.Builder;
import com.mailpilot.audience.segment.application.SqlParts.NullableUuid;
import com.mailpilot.audience.segment.application.SqlParts.SqlPart;
import com.mailpilot.audience.segment.application.SqlParts.UuidArray;
import com.mailpilot.audience.segment.domain.Segment;
import com.mailpilot.audience.segment.domain.SegmentKind;
import com.mailpilot.audience.segment.domain.SegmentRepository;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Segments (module.md 7): saved rules that pick contacts, with AND/OR groups nested up to three levels.
 * Dynamic segments are worked out each time they are used; static ones keep the contacts that matched when
 * their snapshot was taken, until it is taken again. Counts and contacts shown are limited to the contacts
 * the caller may see. Changes are written to the segment's timeline; the entity is audited.
 */
@Service
public class SegmentService {

    static final String VIEW = "audience.segment.view";
    static final String UPDATE = "audience.segment.update";
    static final String DELETE = "audience.segment.delete";
    static final String CONTACT_VIEW = "audience.contact.view";
    static final String LIST_VIEW = "audience.list.view";
    static final String GROUP_VIEW = "audience.group.view";
    static final String TAG_VIEW = "audience.tag.view";

    /** Activity types written here; the screens name them. */
    static final String CREATED = "CREATED";

    static final String UPDATED = "UPDATED";
    static final String SNAPSHOT_TAKEN = "SNAPSHOT_TAKEN";

    public static final int MAX_CAMPAIGN_OPTIONS = 500;

    private static final String SUPPRESSED = "exists (select 1 from suppression s where s.email = lower(k.email))";
    private static final String STATUS =
            "case when k.status = 'SUBSCRIBED' and " + SUPPRESSED + " then 'SUPPRESSED' else k.status end";
    private static final String IN_REACH = " and (cast(? as uuid) is null or k.created_by = cast(? as uuid))";

    private final SegmentRepository segments;
    private final CustomFieldRepository fields;
    private final JdbcTemplate jdbc;
    private final ActivityLog activity;
    private final AuditEventPublisher audit;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public SegmentService(
            SegmentRepository segments,
            CustomFieldRepository fields,
            JdbcTemplate jdbc,
            ActivityLog activity,
            AuditEventPublisher audit,
            ObjectMapper json,
            Clock clock) {
        this.segments = segments;
        this.fields = fields;
        this.jdbc = jdbc;
        this.activity = activity;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ---- reading

    /** What conditions can look at, and how each compares. */
    @Transactional(readOnly = true)
    public List<FieldDef> fields() {
        return SegmentFields.all(fields.findAllByOrderByPositionAscLabelAsc());
    }

    /**
     * Campaigns sent, latest first, to choose from in engagement conditions (T-04). With an OWN-scoped segment
     * permission, only campaigns sent to the caller's own contacts (so their own campaigns) are offered.
     */
    @Transactional(readOnly = true)
    public List<CampaignOption> campaigns() {
        UUID owner = owner(VIEW);
        return jdbc.query(
                "select e.id, e.name, e.sent_at from engagement_campaign e where cast(? as uuid) is null"
                        + " or exists (select 1 from contact_campaign cc join contact k on k.id = cc.contact_id"
                        + " where cc.campaign_id = e.id and k.created_by = cast(? as uuid))"
                        + " order by e.sent_at desc, e.id limit " + MAX_CAMPAIGN_OPTIONS,
                (rs, i) -> new CampaignOption(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getTimestamp("sent_at").toInstant()),
                owner,
                owner);
    }

    @Transactional(readOnly = true)
    public Page<SegmentRow> list(PageQuery query) {
        Page<Segment> page = segments.findAll(spec(query), query.toPageable());
        Map<String, CustomField> custom = customFields();
        return page.map(s -> {
            Resolved r = resolve(s, custom);
            SegmentCount n = count(r.predicate());
            return new SegmentRow(
                    s.getId(),
                    s.getName(),
                    s.getDescription(),
                    s.getKind(),
                    r.conditions(),
                    n.matching(),
                    n.eligible(),
                    s.getSnapshotAt(),
                    s.getCreatedBy(),
                    s.getOwnerName(),
                    s.getCreatedAt(),
                    s.getUpdatedAt());
        });
    }

    @Transactional(readOnly = true)
    public List<SegmentOption> options() {
        return segments.findAllByName(owner(VIEW)).stream()
                .map(s -> new SegmentOption(s.getId(), s.getName(), s.getKind()))
                .toList();
    }

    @Transactional(readOnly = true)
    public SegmentView get(UUID id) {
        return view(find(id), true);
    }

    @Transactional(readOnly = true)
    public Page<SegmentContact> contacts(UUID id, String q, int page, int size) {
        requireContactView();
        return contacts(resolve(find(id), customFields()).predicate(), q, page, size);
    }

    @Transactional(readOnly = true)
    public ActivityPage activity(UUID id, UUID before, int size) {
        find(id);
        return activity.page(SubjectType.SEGMENT, id, before, size);
    }

    /** How many contacts some rules match, and the first of them; the rules need not be saved. */
    @Transactional(readOnly = true)
    public Preview preview(SegmentRule rules, int size) {
        SegmentRule r = SegmentCompiler.normalize(rules);
        SegmentCompiler c = compiler(customFields(), true);
        SqlPart predicate = c.compile(r);
        checkReferences(c);
        List<SegmentContact> first = size > 0 && canSeeContacts()
                ? contacts(predicate, null, 0, size).getContent()
                : List.of();
        return new Preview(count(predicate), first);
    }

    /** A segment for the recipient picker: its name, how many contacts it has, and how to find them. */
    @Transactional(readOnly = true)
    public SegmentUse use(UUID id) {
        Segment s = find(id);
        SqlPart predicate = resolve(s, customFields()).predicate();
        return new SegmentUse(s.getId(), s.getName(), count(predicate).matching(), predicate);
    }

    // ---- changing

    @Transactional
    public SegmentView create(String name, String description, String kind, SegmentRule rules) {
        String n = name(name);
        String d = description(description);
        SegmentKind k = kind(kind, SegmentKind.DYNAMIC);
        SegmentRule r = checked(rules);
        nameFree(n, null, ActorContext.currentOrSystem());
        Segment s = Segment.create(n, d, k, toMap(r), actorName());
        if (k == SegmentKind.STATIC) {
            s.snapshotTaken(Instant.now(clock));
        }
        segments.saveAndFlush(s);
        if (k == SegmentKind.STATIC) {
            snapshot(s, r);
        }
        activity.record(SubjectType.SEGMENT, s.getId(), CREATED, Map.of());
        return view(s, false);
    }

    /** Saving the rules of a static segment, or making a segment static, takes its snapshot again. */
    @Transactional
    public SegmentView update(
            UUID id, long expectedVersion, String name, String description, String kind, SegmentRule rules) {
        Segment s = findToChange(id, UPDATE);
        if (!Objects.equals(s.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this segment; reload and try again");
        }
        String n = name(name);
        String d = description(description);
        SegmentKind k = kind(kind, s.getKind());
        SegmentRule r = checked(rules);
        if (!n.equalsIgnoreCase(s.getName())) {
            nameFree(n, id, s.getCreatedBy());
        }
        boolean wasStatic = s.getKind() == SegmentKind.STATIC;
        List<String> changed = s.update(n, d, k, toMap(r));
        if (changed.isEmpty()) {
            return view(s, false);
        }
        boolean retake =
                k == SegmentKind.STATIC && (!wasStatic || changed.contains("definition") || changed.contains("kind"));
        if (retake) {
            s.snapshotTaken(Instant.now(clock));
        }
        segments.saveAndFlush(s);
        if (retake) {
            snapshot(s, r);
        } else if (k == SegmentKind.DYNAMIC && wasStatic) {
            jdbc.update("delete from segment_member where segment_id = ?", id);
        }
        activity.record(SubjectType.SEGMENT, id, UPDATED, Map.of("fields", changed));
        return view(s, false);
    }

    /** Removes the segment for good; contacts stay as they are. */
    @Transactional
    public void delete(UUID id) {
        Segment s = findToChange(id, DELETE);
        activity.removeFor(SubjectType.SEGMENT, List.of(id));
        segments.delete(s);
        segments.flush();
    }

    /** A new segment with the same rules, called "Copy of …"; a static one gets the same contacts. */
    @Transactional
    public SegmentView copy(UUID id) {
        Segment from = find(id);
        String name = freeCopyName(from.getName());
        Segment s = Segment.create(name, from.getDescription(), from.getKind(), from.getDefinition(), actorName());
        if (from.getKind() == SegmentKind.STATIC) {
            s.snapshotTaken(from.getSnapshotAt());
        }
        segments.saveAndFlush(s);
        if (from.getKind() == SegmentKind.STATIC) {
            jdbc.update(
                    "insert into segment_member (segment_id, contact_id, added_at)"
                            + " select ?, contact_id, added_at from segment_member where segment_id = ?",
                    s.getId(),
                    from.getId());
        }
        activity.record(
                SubjectType.SEGMENT,
                s.getId(),
                CREATED,
                Map.of(
                        "copiedFrom",
                        from.getName(),
                        "copiedFromId",
                        from.getId().toString()));
        return view(s, false);
    }

    /** Works out a static segment's contacts again from its rules. */
    @Transactional
    public SegmentView refresh(UUID id) {
        Segment s = findToChange(id, UPDATE);
        if (s.getKind() != SegmentKind.STATIC) {
            throw new BusinessRuleException("NOT_STATIC", "Only a static segment keeps a snapshot to refresh");
        }
        SegmentRule r = rules(s);
        s.snapshotTaken(Instant.now(clock));
        segments.saveAndFlush(s);
        int count = snapshot(s, r);
        audit.publish(new AuditEvent(
                UuidV7.generate(),
                AuditAction.UPDATE,
                "Segment",
                id.toString(),
                ActorContext.currentOrSystem(),
                TraceIds.current(),
                Instant.now(clock),
                Map.of("snapshot", new FieldChange(null, count)),
                actorName()));
        return view(s, false);
    }

    // ---- rules

    /** The rules checked as for saving: tidy, sensible, at least one condition, naming things that exist. */
    private SegmentRule checked(SegmentRule rules) {
        SegmentRule r = SegmentCompiler.normalize(rules);
        SegmentCompiler c = compiler(customFields(), true);
        c.compile(r);
        if (c.conditions() == 0) {
            throw new BusinessRuleException(
                    "NO_CONDITIONS",
                    "Add at least one condition",
                    List.of(new ApiFieldError("definition", "NO_CONDITIONS", "Add at least one condition")));
        }
        checkReferences(c);
        return r;
    }

    /** Lists, groups and tags named in the rules must exist, and the caller must be allowed to see them. */
    private void checkReferences(SegmentCompiler c) {
        Map<Kind, Set<UUID>> refs = c.references();
        exist(refs.get(Kind.LIST), LIST_VIEW, "contact_list", "lists", "A list in the conditions no longer exists");
        exist(
                refs.get(Kind.GROUP),
                GROUP_VIEW,
                "contact_group",
                "groups",
                "A group in the conditions no longer exists");
        exist(refs.get(Kind.TAG), TAG_VIEW, "tag", "tags", "A tag in the conditions no longer exists");
        Set<UUID> campaigns = refs.get(Kind.ENGAGEMENT);
        if (campaigns != null && !campaigns.isEmpty()) {
            Long found = jdbc.query(
                    con -> {
                        PreparedStatement ps =
                                con.prepareStatement("select count(*) from engagement_campaign where id = any(?)");
                        SqlParts.bind(ps, List.of(new UuidArray(campaigns)));
                        return ps;
                    },
                    rs -> rs.next() ? rs.getLong(1) : 0L);
            if (found == null || found < campaigns.size()) {
                String gone = "Choose campaigns that were sent";
                throw new BusinessRuleException(
                        "UNKNOWN_REFERENCE", gone, List.of(new ApiFieldError("definition", "UNKNOWN_REFERENCE", gone)));
            }
        }
    }

    private void exist(Set<UUID> ids, String permission, String table, String what, String gone) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        if (!has(permission)) {
            throw new PermissionDeniedException("Seeing " + what + " is needed to use them in conditions");
        }
        UUID owner = owner(permission);
        boolean ownerScoped = !"tag".equals(table);
        Long found = jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement("select count(*) from " + table
                            + " where id = any(?) and deleted_at is null"
                            + (ownerScoped ? " and (cast(? as uuid) is null or created_by = cast(? as uuid))" : ""));
                    List<Object> args = new ArrayList<>(List.of(new UuidArray(ids)));
                    if (ownerScoped) {
                        args.add(new NullableUuid(owner));
                        args.add(new NullableUuid(owner));
                    }
                    SqlParts.bind(ps, args);
                    return ps;
                },
                rs -> rs.next() ? rs.getLong(1) : 0L);
        if (found == null || found < ids.size()) {
            throw new BusinessRuleException(
                    "UNKNOWN_REFERENCE", gone, List.of(new ApiFieldError("definition", "UNKNOWN_REFERENCE", gone)));
        }
    }

    /** The lists, groups and tags named in saved rules that no longer exist. */
    private List<String> gone(SegmentCompiler c) {
        List<String> out = new ArrayList<>();
        Map<Kind, Set<UUID>> refs = c.references();
        missing(refs.get(Kind.LIST), "contact_list", "list", out);
        missing(refs.get(Kind.GROUP), "contact_group", "group", out);
        missing(refs.get(Kind.TAG), "tag", "tag", out);
        return out;
    }

    private void missing(Set<UUID> ids, String table, String what, List<String> out) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Long found = jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(
                            "select count(*) from " + table + " where id = any(?) and deleted_at is null");
                    SqlParts.bind(ps, List.of(new UuidArray(ids)));
                    return ps;
                },
                rs -> rs.next() ? rs.getLong(1) : 0L);
        long lost = ids.size() - (found == null ? 0 : found);
        if (lost > 0) {
            out.add(
                    lost == 1
                            ? "A " + what + " in the conditions was deleted; it counts as having no contacts"
                            : lost + " " + what + "s in the conditions were deleted; they count as having no contacts");
        }
    }

    /** A saved segment's rules, compiled leniently; a static segment is its snapshot. */
    private Resolved resolve(Segment s, Map<String, CustomField> custom) {
        SegmentCompiler c = compiler(custom, false);
        SqlPart dynamic = c.compile(rules(s));
        SqlPart predicate = s.getKind() == SegmentKind.STATIC
                ? SqlPart.of(
                        "exists (select 1 from segment_member sm where sm.segment_id = ? and sm.contact_id = k.id)",
                        s.getId())
                : dynamic;
        return new Resolved(predicate, c.conditions(), c);
    }

    private record Resolved(SqlPart predicate, int conditions, SegmentCompiler compiler) {}

    private SegmentCompiler compiler(Map<String, CustomField> custom, boolean strict) {
        return new SegmentCompiler(custom, LocalDate.now(clock.withZone(ZoneOffset.UTC)), strict);
    }

    private Map<String, CustomField> customFields() {
        Map<String, CustomField> out = new LinkedHashMap<>();
        fields.findAllByOrderByPositionAscLabelAsc().forEach(f -> out.put(f.getKey(), f));
        return out;
    }

    private SegmentRule rules(Segment s) {
        return SegmentCompiler.normalize(json.convertValue(s.getDefinition(), SegmentRule.class));
    }

    private Map<String, Object> toMap(SegmentRule r) {
        return json.convertValue(r, new TypeReference<Map<String, Object>>() {});
    }

    // ---- counting and listing contacts

    /** Takes a static segment's snapshot: every live contact its rules match now. */
    private int snapshot(Segment s, SegmentRule r) {
        SqlPart predicate = compiler(customFields(), false).compile(r);
        jdbc.update("delete from segment_member where segment_id = ?", s.getId());
        Builder b = new Builder()
                .add(
                        "insert into segment_member (segment_id, contact_id, added_at) select ?, k.id, ?"
                                + " from contact k where k.deleted_at is null and ",
                        s.getId(),
                        Timestamp.from(s.getSnapshotAt()))
                .add(predicate);
        int count = jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(b.sql());
            SqlParts.bind(ps, b.args());
            return ps;
        });
        activity.record(SubjectType.SEGMENT, s.getId(), SNAPSHOT_TAKEN, Map.of("count", count));
        return count;
    }

    private SegmentCount count(SqlPart predicate) {
        UUID owner = owner(CONTACT_VIEW);
        Builder b = new Builder()
                .add("select " + STATUS + " as st, count(*) as n from contact k where k.deleted_at is null")
                .add(IN_REACH, new NullableUuid(owner), new NullableUuid(owner))
                .add(" and ")
                .add(predicate)
                .add(" group by st");
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (ContactStatus st : ContactStatus.values()) {
            byStatus.put(st.name(), 0L);
        }
        jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(b.sql());
                    SqlParts.bind(ps, b.args());
                    return ps;
                },
                rs -> {
                    byStatus.put(rs.getString("st"), rs.getLong("n"));
                });
        long matching = byStatus.values().stream().mapToLong(Long::longValue).sum();
        return new SegmentCount(matching, byStatus.get(ContactStatus.SUBSCRIBED.name()), byStatus);
    }

    private Page<SegmentContact> contacts(SqlPart predicate, String q, int page, int size) {
        UUID owner = owner(CONTACT_VIEW);
        String like = q == null || q.isBlank() ? null : "%" + escape(q.trim().toLowerCase(Locale.ROOT)) + "%";
        Builder where = new Builder()
                .add(" from contact k where k.deleted_at is null")
                .add(IN_REACH, new NullableUuid(owner), new NullableUuid(owner))
                .add(" and ")
                .add(predicate);
        if (like != null) {
            where.add(" and k.search_text like ? escape '\\'", like);
        }
        Long total = jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement("select count(*)" + where.sql());
                    SqlParts.bind(ps, where.args());
                    return ps;
                },
                rs -> rs.next() ? rs.getLong(1) : 0L);
        List<Object> args = new ArrayList<>(where.args());
        args.add(size);
        args.add((long) page * size);
        List<SegmentContact> rows = jdbc.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(
                            "select k.id, k.email, k.first_name, k.last_name, k.company, k.owner_name, " + STATUS
                                    + " as st" + where.sql() + " order by lower(k.email), k.id limit ? offset ?");
                    SqlParts.bind(ps, args);
                    return ps;
                },
                (rs, i) -> new SegmentContact(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("first_name"),
                        rs.getString("last_name"),
                        rs.getString("company"),
                        rs.getString("st"),
                        rs.getString("owner_name")));
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    // ---- helpers

    private SegmentView view(Segment s, boolean withProblems) {
        Resolved r = resolve(s, customFields());
        SegmentCount n = count(r.predicate());
        List<String> problems = new ArrayList<>();
        if (withProblems) {
            problems.addAll(r.compiler().problems());
            problems.addAll(gone(r.compiler()));
        }
        return new SegmentView(
                s.getId(),
                s.getName(),
                s.getDescription(),
                s.getKind(),
                rules(s),
                r.conditions(),
                n.matching(),
                n.eligible(),
                s.getSnapshotAt(),
                problems,
                s.getCreatedBy(),
                s.getOwnerName(),
                s.getCreatedAt(),
                s.getUpdatedAt(),
                s.getVersion() == null ? 0 : s.getVersion());
    }

    /** A segment the caller may see: with an OWN view permission only their own; others are "not found". */
    private Segment find(UUID id) {
        UUID owner = owner(VIEW);
        return segments.findById(id)
                .filter(s -> owner == null || owner.equals(s.getCreatedBy()))
                .orElseThrow(() -> NotFoundException.of("Segment"));
    }

    /** A segment the caller may change with {@code permission}: with OWN scope, their own only. */
    private Segment findToChange(UUID id, String permission) {
        Segment s = find(id);
        UUID owner = owner(permission);
        if (owner != null && !owner.equals(s.getCreatedBy())) {
            throw NotFoundException.of("Segment");
        }
        return s;
    }

    /** No other segment of {@code owner} has this name (names are unique per person). */
    private void nameFree(String name, UUID self, UUID owner) {
        segments.findByName(name, owner)
                .filter(other -> !other.getId().equals(self))
                .ifPresent(other -> {
                    throw new ConflictException("SEGMENT_NAME_TAKEN", "There is already a segment called " + name);
                });
    }

    private String freeCopyName(String original) {
        String base = "Copy of " + original;
        if (base.length() > 95) {
            base = base.substring(0, 95).trim();
        }
        String name = base;
        UUID me = ActorContext.currentOrSystem();
        for (int i = 2; segments.findByName(name, me).isPresent(); i++) {
            name = base + " (" + i + ")";
        }
        return name;
    }

    private Specification<Segment> spec(PageQuery query) {
        List<Specification<Segment>> parts = new ArrayList<>();
        for (FilterCriterion f : query.filters()) {
            List<SegmentKind> kinds;
            try {
                kinds = f.values().stream()
                        .map(v -> SegmentKind.valueOf(v.trim().toUpperCase(Locale.ROOT)))
                        .toList();
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(
                        ErrorCodes.INVALID_QUERY,
                        "invalid value for '" + f.field() + "'",
                        List.of(new ApiFieldError(
                                f.field(), "INVALID_VALUE", "invalid value for '" + f.field() + "'")));
            }
            parts.add((root, cq, cb) -> root.get("kind").in(kinds));
        }
        query.search()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .ifPresent(text -> parts.add((root, cq, cb) ->
                        cb.like(cb.lower(root.get("name")), "%" + escape(text.toLowerCase(Locale.ROOT)) + "%", '\\')));
        UUID owner = owner(VIEW);
        if (owner != null) {
            parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), owner));
        }
        return Specification.allOf(parts);
    }

    private static boolean has(String permission) {
        return MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission(permission))
                .orElse(false);
    }

    private static boolean canSeeContacts() {
        return has(CONTACT_VIEW);
    }

    private static void requireContactView() {
        if (!canSeeContacts()) {
            throw new PermissionDeniedException("Seeing contacts is needed to see who is in a segment");
        }
    }

    /** The creator the caller is limited to with a permission (OWN scope), or null for all. */
    private static UUID owner(String permission) {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(permission))
                .map(MailPilotPrincipal::userId)
                .orElse(null);
    }

    private static String actorName() {
        return ActorContext.currentName().orElse("Someone");
    }

    /** DYNAMIC or STATIC, case ignored; none keeps {@code otherwise}. */
    private static SegmentKind kind(String raw, SegmentKind otherwise) {
        if (raw == null || raw.isBlank()) {
            return otherwise;
        }
        try {
            return SegmentKind.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_KIND", "kind", "A segment is DYNAMIC or STATIC");
        }
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the segment a name");
        }
        if (n.length() > 100) {
            throw rule("NAME_TOO_LONG", "name", "At most 100 characters");
        }
        return n;
    }

    private static String description(String raw) {
        String d = raw == null ? null : raw.trim();
        if (d != null && d.length() > 500) {
            throw rule("DESCRIPTION_TOO_LONG", "description", "At most 500 characters");
        }
        return d == null || d.isEmpty() ? null : d;
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
