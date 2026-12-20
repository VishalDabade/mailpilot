package com.mailpilot.audience.group.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.application.AudienceProperties;
import com.mailpilot.audience.group.application.GroupViews.AddResult;
import com.mailpilot.audience.group.application.GroupViews.DeletedGroup;
import com.mailpilot.audience.group.application.GroupViews.GroupInput;
import com.mailpilot.audience.group.application.GroupViews.GroupOption;
import com.mailpilot.audience.group.application.GroupViews.GroupRow;
import com.mailpilot.audience.group.application.GroupViews.GroupView;
import com.mailpilot.audience.group.application.GroupViews.MoveResult;
import com.mailpilot.audience.group.application.GroupViews.RemoveResult;
import com.mailpilot.audience.group.domain.ContactGroup;
import com.mailpilot.audience.group.domain.ContactGroupRepository;
import com.mailpilot.audience.group.domain.GroupMember;
import com.mailpilot.audience.group.domain.GroupMemberRepository;
import com.mailpilot.audience.group.domain.GroupMemberRepository.GroupCount;
import com.mailpilot.audience.group.domain.GroupStatus;
import com.mailpilot.audience.list.domain.ContactList;
import com.mailpilot.audience.list.domain.ContactListRepository;
import com.mailpilot.audience.tag.application.TagService;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.FilterOperator;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Groups: create, change, duplicate, delete and restore them, and put contacts in them (chosen ones, or
 * every contact of some lists), take them out or move them to another group. Each change is written to
 * the timeline of the group and of every contact concerned, in the same transaction.
 */
@Service
public class GroupService {

    /** The most contacts one add, remove or move may name. */
    public static final int MAX_CONTACTS = 1000;

    /** The most contacts adding lists, or duplicating a group, may bring in at once. */
    public static final int MAX_BULK = 100_000;

    /** Activity types written here; the screens name them. */
    static final String CREATED = "CREATED";

    static final String UPDATED = "UPDATED";
    static final String DELETED = "DELETED";
    static final String RESTORED = "RESTORED";
    static final String CONTACTS_ADDED = "CONTACTS_ADDED";
    static final String CONTACTS_REMOVED = "CONTACTS_REMOVED";
    static final String CONTACTS_MOVED_OUT = "CONTACTS_MOVED_OUT";
    static final String CONTACTS_MOVED_IN = "CONTACTS_MOVED_IN";
    static final String ADDED_TO_GROUP = "ADDED_TO_GROUP";
    static final String REMOVED_FROM_GROUP = "REMOVED_FROM_GROUP";
    static final String MOVED_BETWEEN_GROUPS = "MOVED_BETWEEN_GROUPS";

    private final ContactGroupRepository groups;
    private final GroupMemberRepository members;
    private final ContactListRepository lists;
    private final ActivityLog activity;
    private final AuditEventPublisher audit;
    private final AudienceProperties props;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public GroupService(
            ContactGroupRepository groups,
            GroupMemberRepository members,
            ContactListRepository lists,
            ActivityLog activity,
            AuditEventPublisher audit,
            AudienceProperties props,
            ObjectMapper json,
            Clock clock) {
        this.groups = groups;
        this.members = members;
        this.lists = lists;
        this.activity = activity;
        this.audit = audit;
        this.props = props;
        this.json = json;
        this.clock = clock;
    }

    // ---- reading

    @Transactional(readOnly = true)
    public Page<GroupRow> list(PageQuery query) {
        Page<ContactGroup> page = groups.findAll(spec(query), query.toPageable());
        Map<UUID, GroupCount> counts =
                counts(page.getContent().stream().map(ContactGroup::getId).toList());
        return page.map(g -> {
            GroupCount n = counts.get(g.getId());
            return new GroupRow(
                    g.getId(),
                    g.getName(),
                    g.getDescription(),
                    g.getCategory(),
                    g.getColor(),
                    g.getStatus().name(),
                    n == null ? 0 : n.getContacts(),
                    n == null ? 0 : n.getSubscribed(),
                    g.getCreatedBy(),
                    g.getOwnerName(),
                    g.getCreatedAt(),
                    g.getUpdatedAt());
        });
    }

    /** Every group the caller may see, or with {@code editable} only those whose contacts they may change. */
    @Transactional(readOnly = true)
    public List<GroupOption> options(boolean editable) {
        UUID owner = GroupAccess.ownerFilter(editable ? GroupAccess.UPDATE : GroupAccess.VIEW)
                .orElse(null);
        return groups.findAllByName(owner).stream()
                .map(g -> new GroupOption(
                        g.getId(), g.getName(), g.getColor(), g.getStatus().name()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<String> categories() {
        return groups.categories().stream()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    @Transactional(readOnly = true)
    public GroupView get(UUID id) {
        return view(find(id, GroupAccess.VIEW));
    }

    @Transactional(readOnly = true)
    public ActivityPage activity(UUID id, UUID before, int size) {
        find(id, GroupAccess.VIEW);
        return activity.page(SubjectType.GROUP, id, before, size);
    }

    // ---- changing the group

    @Transactional
    public GroupView create(GroupInput in) {
        ContactGroup.Settings s = settings(in);
        nameFree(s.name(), null, ActorContext.currentOrSystem());
        ContactGroup g = ContactGroup.create(s, actorName());
        groups.saveAndFlush(g);
        activity.record(SubjectType.GROUP, g.getId(), CREATED, Map.of());
        return view(g);
    }

    @Transactional
    public GroupView update(UUID id, long expectedVersion, GroupInput in) {
        ContactGroup g = find(id, GroupAccess.UPDATE);
        if (!Objects.equals(g.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this group; reload and try again");
        }
        ContactGroup.Settings s = settings(in);
        if (!s.name().equalsIgnoreCase(g.getName())) {
            nameFree(s.name(), id, g.getCreatedBy());
        }
        List<String> changed = g.update(s);
        if (!changed.isEmpty()) {
            groups.saveAndFlush(g);
            activity.record(SubjectType.GROUP, id, UPDATED, Map.of("fields", changed));
        }
        return view(g);
    }

    /**
     * A new group with the same settings and contacts (those the caller can see), under a new name.
     */
    @Transactional
    public GroupView duplicate(UUID id, String name) {
        ContactGroup source = find(id, GroupAccess.VIEW);
        GroupAccess.require(GroupAccess.CREATE, "Creating groups is needed to duplicate one");
        UUID owner = GroupAccess.contactOwner();
        ContactGroup.Settings old = source.settings();
        ContactGroup.Settings s =
                new ContactGroup.Settings(name(name), old.description(), old.category(), old.color(), old.status());
        nameFree(s.name(), null, ActorContext.currentOrSystem());
        GroupCount current = counts(List.of(id)).get(id);
        long size = current == null ? 0 : current.getContacts();
        tooMany(size, "The group has more than " + MAX_BULK + " contacts; it cannot be duplicated at once");
        ContactGroup copy = ContactGroup.create(s, actorName());
        groups.saveAndFlush(copy);
        Instant now = Instant.now(clock);
        long copied = members.copy(
                copy.getId(),
                id,
                owner,
                GroupMember.Source.COPY.name(),
                now,
                actor(),
                actorName(),
                ADDED_TO_GROUP,
                details(ref("group", copy)));
        activity.record(
                SubjectType.GROUP,
                copy.getId(),
                CREATED,
                now,
                Map.of("copiedFrom", source.getName(), "copiedFromId", id.toString(), "count", copied));
        if (copied > 0) {
            publishMembers(copy, "contactsAdded", copied);
        }
        return view(copy);
    }

    @Transactional
    public void delete(UUID id) {
        ContactGroup g = find(id, GroupAccess.DELETE);
        g.markDeleted(Instant.now(clock));
        groups.saveAndFlush(g);
        activity.record(SubjectType.GROUP, id, DELETED, Map.of());
    }

    @Transactional
    public GroupView restore(UUID id) {
        ContactGroup g = groups.findDeleted(id).orElseThrow(() -> NotFoundException.of("Group"));
        GroupAccess.check(g, GroupAccess.DELETE);
        groups.findByName(g.getName(), g.getCreatedBy()).ifPresent(other -> {
            throw new ConflictException(
                    "GROUP_NAME_TAKEN",
                    "Another group is now called " + g.getName() + "; rename or delete that one first");
        });
        g.restore();
        groups.saveAndFlush(g);
        activity.record(SubjectType.GROUP, id, RESTORED, Map.of());
        return view(g);
    }

    @Transactional(readOnly = true)
    public Page<DeletedGroup> deleted(int page, int size) {
        return groups.findAllDeleted(
                        GroupAccess.ownerFilter(GroupAccess.DELETE).orElse(null), PageRequest.of(page, size))
                .map(g -> new DeletedGroup(
                        g.getId(),
                        g.getName(),
                        g.getDeletedAt(),
                        g.getDeletedAt().plus(props.deletedKeptFor())));
    }

    /**
     * Removes groups deleted longer ago than {@code deleted-kept-for}, with their members and activity.
     * The contacts stay. Each removal is audited.
     *
     * @return groups removed
     */
    @Transactional
    public int purgeDeleted() {
        List<UUID> ids = groups.findDeletedBefore(Instant.now(clock).minus(props.deletedKeptFor()));
        if (ids.isEmpty()) {
            return 0;
        }
        activity.removeFor(SubjectType.GROUP, ids);
        int removed = groups.purge(ids);
        for (UUID id : ids) {
            publish(AuditAction.DELETE, id, Map.of(), ActorContext.SYSTEM, "MailPilot");
        }
        return removed;
    }

    // ---- changing who is in the group

    /** The name of a group the caller may change; others are refused (checked before a bulk action starts). */
    @Transactional(readOnly = true)
    public String editableName(UUID id) {
        return find(id, GroupAccess.UPDATE).getName();
    }

    /** Puts chosen contacts in the group. Deleted contacts and contacts out of reach are skipped. */
    @Transactional
    public AddResult addContacts(UUID id, Collection<UUID> contactIds) {
        ContactGroup g = find(id, GroupAccess.UPDATE);
        UUID owner = GroupAccess.contactOwner();
        Set<UUID> wanted = wanted(contactIds);
        long reachable = members.reachable(wanted, owner);
        long added = members.add(
                id,
                wanted,
                owner,
                GroupMember.Source.MANUAL.name(),
                Instant.now(clock),
                actor(),
                actorName(),
                ADDED_TO_GROUP,
                details(ref("group", g)));
        if (added > 0) {
            activity.record(SubjectType.GROUP, id, CONTACTS_ADDED, Map.of("count", added));
            publishMembers(g, "contactsAdded", added);
        }
        return new AddResult(added, reachable - added, wanted.size() - reachable);
    }

    /** Puts every contact of the chosen lists (that the caller can see) in the group. */
    @Transactional
    public AddResult addFromLists(UUID id, Collection<UUID> listIds) {
        ContactGroup g = find(id, GroupAccess.UPDATE);
        GroupAccess.require(GroupAccess.LIST_VIEW, "Seeing lists is needed to add their contacts");
        UUID owner = GroupAccess.contactOwner();
        Set<UUID> wanted = new LinkedHashSet<>(listIds == null ? List.of() : listIds);
        wanted.remove(null);
        if (wanted.isEmpty() || wanted.size() > 50) {
            throw rule("NO_LISTS", "listIds", "Choose between 1 and 50 lists");
        }
        UUID listOwner = GroupAccess.ownerFilter(GroupAccess.LIST_VIEW).orElse(null);
        List<ContactList> chosen = lists.findAllById(wanted).stream()
                .filter(l -> listOwner == null || listOwner.equals(l.getCreatedBy()))
                .toList();
        if (chosen.size() != wanted.size()) {
            throw rule("UNKNOWN_LIST", "listIds", "One of the lists no longer exists");
        }
        long total = members.countOnLists(wanted, owner);
        tooMany(total, "The lists hold more than " + MAX_BULK + " contacts; choose fewer lists");
        List<String> names = chosen.stream()
                .map(ContactList::getName)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
        Map<String, Object> detail = new LinkedHashMap<>(ref("group", g));
        detail.put("lists", names);
        long added = members.addFromLists(
                id,
                wanted,
                owner,
                GroupMember.Source.LIST.name(),
                Instant.now(clock),
                actor(),
                actorName(),
                ADDED_TO_GROUP,
                details(detail));
        if (added > 0) {
            activity.record(SubjectType.GROUP, id, CONTACTS_ADDED, Map.of("count", added, "lists", names));
            publishMembers(g, "contactsAdded", added);
        }
        return new AddResult(added, total - added, 0);
    }

    /** Takes contacts out of the group; the contacts themselves stay. */
    @Transactional
    public RemoveResult removeContacts(UUID id, Collection<UUID> contactIds) {
        ContactGroup g = find(id, GroupAccess.UPDATE);
        UUID owner = GroupAccess.contactOwner();
        Set<UUID> wanted = wanted(contactIds);
        long removed = members.remove(
                id,
                wanted,
                owner,
                Instant.now(clock),
                actor(),
                actorName(),
                REMOVED_FROM_GROUP,
                details(ref("group", g)));
        if (removed > 0) {
            activity.record(SubjectType.GROUP, id, CONTACTS_REMOVED, Map.of("count", removed));
            publishMembers(g, "contactsRemoved", removed);
        }
        return new RemoveResult(removed, wanted.size() - removed);
    }

    /** Moves contacts from this group to another. Needs the right to change both groups. */
    @Transactional
    public MoveResult moveContacts(UUID id, Collection<UUID> contactIds, UUID toId) {
        if (id.equals(toId)) {
            throw rule("SAME_GROUP", "toGroupId", "Choose another group to move the contacts to");
        }
        ContactGroup from = find(id, GroupAccess.UPDATE);
        ContactGroup to = groups.findById(toId)
                .map(t -> GroupAccess.check(t, GroupAccess.UPDATE))
                .orElseThrow(() -> rule("UNKNOWN_GROUP", "toGroupId", "The other group no longer exists"));
        UUID owner = GroupAccess.contactOwner();
        Set<UUID> wanted = wanted(contactIds);
        Map<String, Object> detail = new LinkedHashMap<>(ref("from", from));
        detail.putAll(ref("to", to));
        GroupMemberRepository.Moved r = members.move(
                id,
                wanted,
                toId,
                owner,
                Instant.now(clock),
                actor(),
                actorName(),
                MOVED_BETWEEN_GROUPS,
                details(detail));
        if (r.getMoved() > 0) {
            activity.record(
                    SubjectType.GROUP, id, CONTACTS_MOVED_OUT, Map.of("count", r.getMoved(), "to", to.getName()));
            activity.record(
                    SubjectType.GROUP,
                    toId,
                    CONTACTS_MOVED_IN,
                    Map.of("count", r.getMoved(), "added", r.getAdded(), "from", from.getName()));
            publishMembers(from, "contactsRemoved", r.getMoved());
            if (r.getAdded() > 0) {
                publishMembers(to, "contactsAdded", r.getAdded());
            }
        }
        return new MoveResult(r.getMoved(), r.getMoved() - r.getAdded(), wanted.size() - r.getMoved());
    }

    // ---- helpers

    private ContactGroup.Settings settings(GroupInput in) {
        String category = trimToNull(in.category());
        if (category != null && category.length() > 60) {
            throw rule("CATEGORY_TOO_LONG", "category", "At most 60 characters");
        }
        if (category != null) {
            String typed = category;
            category = groups.categorySpelling(typed).orElse(typed);
        }
        String color = in.color() == null || in.color().isBlank()
                ? "blue"
                : in.color().trim().toLowerCase(Locale.ROOT);
        if (!TagService.COLORS.contains(color)) {
            throw rule("INVALID_COLOR", "color", "Choose one of: " + String.join(", ", TagService.COLORS));
        }
        GroupStatus status;
        try {
            status = in.status() == null || in.status().isBlank()
                    ? GroupStatus.ACTIVE
                    : GroupStatus.valueOf(in.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_STATUS", "status", "A group is active or inactive");
        }
        String description = trimToNull(in.description());
        if (description != null && description.length() > 500) {
            throw rule("DESCRIPTION_TOO_LONG", "description", "At most 500 characters");
        }
        return new ContactGroup.Settings(name(in.name()), description, category, color, status);
    }

    private static void tooMany(long count, String message) {
        if (count > MAX_BULK) {
            throw rule("TOO_MANY_CONTACTS", "contactIds", message);
        }
    }

    private static Set<UUID> wanted(Collection<UUID> contactIds) {
        Set<UUID> wanted = new LinkedHashSet<>(contactIds == null ? List.of() : contactIds);
        wanted.remove(null);
        if (wanted.isEmpty()) {
            throw rule("NO_CONTACTS", "contactIds", "Choose at least one contact");
        }
        if (wanted.size() > MAX_CONTACTS) {
            throw rule("TOO_MANY_CONTACTS", "contactIds", "At most " + MAX_CONTACTS + " contacts at a time");
        }
        return wanted;
    }

    private static Map<String, Object> ref(String prefix, ContactGroup g) {
        return Map.of(prefix, g.getName(), prefix + "Id", g.getId().toString());
    }

    private String details(Map<String, Object> details) {
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void publishMembers(ContactGroup g, String what, long count) {
        publish(AuditAction.UPDATE, g.getId(), Map.of(what, new FieldChange(null, count)), actor(), actorName());
    }

    private void publish(AuditAction action, UUID id, Map<String, FieldChange> changes, UUID actor, String name) {
        audit.publish(new AuditEvent(
                UuidV7.generate(),
                action,
                "ContactGroup",
                id.toString(),
                actor,
                TraceIds.current(),
                Instant.now(clock),
                changes,
                name));
    }

    private Specification<ContactGroup> spec(PageQuery query) {
        List<Specification<ContactGroup>> parts = new ArrayList<>();
        GroupAccess.ownerFilter(GroupAccess.VIEW)
                .ifPresent(me -> parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), me)));
        for (FilterCriterion f : query.filters()) {
            if (f.operator() != FilterOperator.EQ && f.operator() != FilterOperator.IN) {
                throw badFilter(f.field());
            }
            List<String> values = f.values().stream().map(String::trim).toList();
            try {
                parts.add(
                        switch (f.field()) {
                            case "status" -> {
                                List<GroupStatus> s = values.stream()
                                        .map(v -> GroupStatus.valueOf(v.toUpperCase(Locale.ROOT)))
                                        .toList();
                                yield (root, cq, cb) -> root.get("status").in(s);
                            }
                            case "category" -> {
                                List<String> c = values.stream()
                                        .map(v -> v.toLowerCase(Locale.ROOT))
                                        .toList();
                                yield (root, cq, cb) ->
                                        cb.lower(root.get("category")).in(c);
                            }
                            case "ownerId" -> {
                                List<UUID> o =
                                        values.stream().map(UUID::fromString).toList();
                                yield (root, cq, cb) -> root.get("createdBy").in(o);
                            }
                            default -> throw badFilter(f.field());
                        });
            } catch (IllegalArgumentException e) {
                throw badFilter(f.field());
            }
        }
        query.search()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .ifPresent(text -> parts.add((root, cq, cb) ->
                        cb.like(cb.lower(root.get("name")), "%" + escape(text.toLowerCase(Locale.ROOT)) + "%", '\\')));
        return Specification.allOf(parts);
    }

    private static BadRequestException badFilter(String field) {
        String message = "invalid filter on '" + field + "'";
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY, message, List.of(new ApiFieldError(field, "INVALID_VALUE", message)));
    }

    private Map<UUID, GroupCount> counts(List<UUID> ids) {
        Map<UUID, GroupCount> out = new HashMap<>();
        if (!ids.isEmpty()) {
            members.countPerGroup(ids).forEach(c -> out.put(c.getGroupId(), c));
        }
        return out;
    }

    private ContactGroup find(UUID id, String permission) {
        return GroupAccess.check(groups.findById(id).orElseThrow(() -> NotFoundException.of("Group")), permission);
    }

    /** No other group of {@code owner} has this name (names are unique per person). */
    private void nameFree(String name, UUID self, UUID owner) {
        groups.findByName(name, owner)
                .filter(other -> !other.getId().equals(self))
                .ifPresent(other -> {
                    throw new ConflictException("GROUP_NAME_TAKEN", "There is already a group called " + name);
                });
    }

    private GroupView view(ContactGroup g) {
        GroupCount n = counts(List.of(g.getId())).get(g.getId());
        return new GroupView(
                g.getId(),
                g.getName(),
                g.getDescription(),
                g.getCategory(),
                g.getColor(),
                g.getStatus().name(),
                n == null ? 0 : n.getContacts(),
                n == null ? 0 : n.getSubscribed(),
                g.getCreatedBy(),
                g.getOwnerName(),
                g.getCreatedAt(),
                g.getUpdatedAt(),
                g.getVersion() == null ? 0 : g.getVersion());
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the group a name");
        }
        if (n.length() > 100) {
            throw rule("NAME_TOO_LONG", "name", "At most 100 characters");
        }
        return n;
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim().replaceAll("\\s+", " ");
    }

    private static UUID actor() {
        return ActorContext.currentOrSystem();
    }

    private static String actorName() {
        return ActorContext.currentName().orElse("Someone");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
