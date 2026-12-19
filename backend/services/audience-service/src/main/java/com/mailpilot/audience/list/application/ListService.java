package com.mailpilot.audience.list.application;

import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.application.AudienceProperties;
import com.mailpilot.audience.list.application.ListViews.AddResult;
import com.mailpilot.audience.list.application.ListViews.DeletedList;
import com.mailpilot.audience.list.application.ListViews.ListOption;
import com.mailpilot.audience.list.application.ListViews.ListRow;
import com.mailpilot.audience.list.application.ListViews.ListView;
import com.mailpilot.audience.list.application.ListViews.MoveResult;
import com.mailpilot.audience.list.application.ListViews.RemoveResult;
import com.mailpilot.audience.list.domain.ContactList;
import com.mailpilot.audience.list.domain.ContactListRepository;
import com.mailpilot.audience.list.domain.ListMemberRepository;
import com.mailpilot.audience.list.domain.ListMemberRepository.ListCount;
import com.mailpilot.audience.list.domain.MemberSource;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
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
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
 * Lists: create, rename, delete and restore them, and put contacts on them, take them off or move them
 * to another list, up to {@link #MAX_CONTACTS} at a time. Each change is written to the timeline of the
 * list and of every contact concerned, in the same transaction.
 */
@Service
public class ListService {

    /** The most contacts one add, remove or move may name. */
    public static final int MAX_CONTACTS = 1000;

    /** Activity types written here; the screens name them. */
    static final String CREATED = "CREATED";

    static final String UPDATED = "UPDATED";
    static final String DELETED = "DELETED";
    static final String RESTORED = "RESTORED";
    static final String CONTACTS_ADDED = "CONTACTS_ADDED";
    static final String CONTACTS_REMOVED = "CONTACTS_REMOVED";
    static final String CONTACTS_MOVED_OUT = "CONTACTS_MOVED_OUT";
    static final String CONTACTS_MOVED_IN = "CONTACTS_MOVED_IN";
    static final String ADDED_TO_LIST = "ADDED_TO_LIST";
    static final String REMOVED_FROM_LIST = "REMOVED_FROM_LIST";
    static final String MOVED_BETWEEN_LISTS = "MOVED_BETWEEN_LISTS";

    private final ContactListRepository lists;
    private final ListMemberRepository members;
    private final ActivityLog activity;
    private final AuditEventPublisher audit;
    private final AudienceProperties props;
    private final Clock clock;

    public ListService(
            ContactListRepository lists,
            ListMemberRepository members,
            ActivityLog activity,
            AuditEventPublisher audit,
            AudienceProperties props,
            Clock clock) {
        this.lists = lists;
        this.members = members;
        this.activity = activity;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    // ---- reading

    @Transactional(readOnly = true)
    public Page<ListRow> list(PageQuery query) {
        Page<ContactList> page = lists.findAll(spec(query), query.toPageable());
        Map<UUID, ListCount> counts =
                counts(page.getContent().stream().map(ContactList::getId).toList());
        return page.map(l -> {
            ListCount n = counts.get(l.getId());
            return new ListRow(
                    l.getId(),
                    l.getName(),
                    l.getDescription(),
                    n == null ? 0 : n.getContacts(),
                    n == null ? 0 : n.getSubscribed(),
                    l.getCreatedBy(),
                    l.getOwnerName(),
                    l.getCreatedAt(),
                    l.getUpdatedAt());
        });
    }

    /** Every list the caller may see, or with {@code editable} only those whose contacts they may change. */
    @Transactional(readOnly = true)
    public List<ListOption> options(boolean editable) {
        UUID owner = ListAccess.ownerFilter(editable ? ListAccess.UPDATE : ListAccess.VIEW)
                .orElse(null);
        return lists.findAllByName(owner).stream()
                .map(l -> new ListOption(l.getId(), l.getName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ListView get(UUID id) {
        return view(find(id, ListAccess.VIEW));
    }

    @Transactional(readOnly = true)
    public ActivityPage activity(UUID id, UUID before, int size) {
        find(id, ListAccess.VIEW);
        return activity.page(SubjectType.LIST, id, before, size);
    }

    // ---- changing the list

    @Transactional
    public ListView create(String name, String description) {
        String n = name(name);
        String d = description(description);
        nameFree(n, null, ActorContext.currentOrSystem());
        ContactList l = ContactList.create(n, d, ActorContext.currentName().orElse("Someone"));
        lists.saveAndFlush(l);
        activity.record(SubjectType.LIST, l.getId(), CREATED, Map.of());
        return view(l);
    }

    @Transactional
    public ListView update(UUID id, long expectedVersion, String name, String description) {
        ContactList l = find(id, ListAccess.UPDATE);
        if (!Objects.equals(l.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this list; reload and try again");
        }
        String n = name(name);
        String d = description(description);
        if (!n.equalsIgnoreCase(l.getName())) {
            nameFree(n, id, l.getCreatedBy());
        }
        List<String> changed = l.update(n, d);
        if (!changed.isEmpty()) {
            lists.saveAndFlush(l);
            activity.record(SubjectType.LIST, id, UPDATED, Map.of("fields", changed));
        }
        return view(l);
    }

    /** The list's contacts stay as they are; a deleted list can be restored for {@code deleted-kept-for}. */
    @Transactional
    public void delete(UUID id) {
        ContactList l = find(id, ListAccess.DELETE);
        l.markDeleted(Instant.now(clock));
        lists.saveAndFlush(l);
        activity.record(SubjectType.LIST, id, DELETED, Map.of());
    }

    @Transactional
    public ListView restore(UUID id) {
        ContactList l = lists.findDeleted(id).orElseThrow(() -> NotFoundException.of("List"));
        ListAccess.check(l, ListAccess.DELETE);
        lists.findByName(l.getName(), l.getCreatedBy()).ifPresent(other -> {
            throw new ConflictException(
                    "LIST_NAME_TAKEN",
                    "Another list is now called " + l.getName() + "; rename or delete that one first");
        });
        l.restore();
        lists.saveAndFlush(l);
        activity.record(SubjectType.LIST, id, RESTORED, Map.of());
        return view(l);
    }

    @Transactional(readOnly = true)
    public Page<DeletedList> deleted(int page, int size) {
        return lists.findAllDeleted(ListAccess.ownerFilter(ListAccess.DELETE).orElse(null), PageRequest.of(page, size))
                .map(l -> new DeletedList(
                        l.getId(),
                        l.getName(),
                        l.getDeletedAt(),
                        l.getDeletedAt().plus(props.deletedKeptFor())));
    }

    /**
     * Removes lists deleted longer ago than {@code deleted-kept-for}, with their members and activity.
     * The contacts stay. Each removal is audited.
     *
     * @return lists removed
     */
    @Transactional
    public int purgeDeleted() {
        List<UUID> ids = lists.findDeletedBefore(Instant.now(clock).minus(props.deletedKeptFor()));
        if (ids.isEmpty()) {
            return 0;
        }
        activity.removeFor(SubjectType.LIST, ids);
        int removed = lists.purge(ids);
        for (UUID id : ids) {
            publish(AuditAction.DELETE, id, Map.of(), ActorContext.SYSTEM, "MailPilot");
        }
        return removed;
    }

    // ---- changing who is on the list

    /** The name of a list the caller may change; others are refused (checked before a bulk action starts). */
    @Transactional(readOnly = true)
    public String editableName(UUID id) {
        return find(id, ListAccess.UPDATE).getName();
    }

    /** Puts contacts on the list. Deleted contacts and contacts out of the caller's reach are skipped. */
    @Transactional
    public AddResult addContacts(UUID id, Collection<UUID> contactIds) {
        ContactList l = find(id, ListAccess.UPDATE);
        Set<UUID> wanted = wanted(contactIds);
        List<UUID> reachable = members.reachable(wanted, contactOwner());
        Set<UUID> toAdd = new LinkedHashSet<>(reachable);
        toAdd.removeAll(onList(id, reachable));
        put(l, toAdd, MemberSource.MANUAL);
        if (!toAdd.isEmpty()) {
            activity.record(SubjectType.LIST, id, CONTACTS_ADDED, Map.of("count", toAdd.size()));
            activity.recordMany(SubjectType.CONTACT, toAdd, ADDED_TO_LIST, ref("list", l));
            publishMembers(l, "contactsAdded", toAdd.size());
        }
        return new AddResult(toAdd.size(), reachable.size() - toAdd.size(), wanted.size() - reachable.size());
    }

    /** Takes contacts off the list; the contacts themselves stay. */
    @Transactional
    public RemoveResult removeContacts(UUID id, Collection<UUID> contactIds) {
        ContactList l = find(id, ListAccess.UPDATE);
        Set<UUID> wanted = wanted(contactIds);
        List<UUID> toRemove = onList(id, members.reachable(wanted, contactOwner()));
        if (!toRemove.isEmpty()) {
            members.remove(id, toRemove);
            activity.record(SubjectType.LIST, id, CONTACTS_REMOVED, Map.of("count", toRemove.size()));
            activity.recordMany(SubjectType.CONTACT, toRemove, REMOVED_FROM_LIST, ref("list", l));
            publishMembers(l, "contactsRemoved", toRemove.size());
        }
        return new RemoveResult(toRemove.size(), wanted.size() - toRemove.size());
    }

    /**
     * Moves contacts from this list to another: they are taken off this one and put on the other (where
     * some may be already). Needs the right to change both lists.
     */
    @Transactional
    public MoveResult moveContacts(UUID id, Collection<UUID> contactIds, UUID toId) {
        if (id.equals(toId)) {
            throw rule("SAME_LIST", "toListId", "Choose another list to move the contacts to");
        }
        ContactList from = find(id, ListAccess.UPDATE);
        ContactList to = lists.findById(toId)
                .map(t -> ListAccess.check(t, ListAccess.UPDATE))
                .orElseThrow(() -> rule("UNKNOWN_LIST", "toListId", "The other list no longer exists"));
        Set<UUID> wanted = wanted(contactIds);
        List<UUID> moving = onList(id, members.reachable(wanted, contactOwner()));
        Set<UUID> toAdd = new LinkedHashSet<>(moving);
        toAdd.removeAll(onList(toId, moving));
        if (!moving.isEmpty()) {
            members.remove(id, moving);
            put(to, toAdd, MemberSource.MOVE);
            activity.record(
                    SubjectType.LIST, id, CONTACTS_MOVED_OUT, Map.of("count", moving.size(), "to", to.getName()));
            activity.record(
                    SubjectType.LIST,
                    toId,
                    CONTACTS_MOVED_IN,
                    Map.of("count", moving.size(), "added", toAdd.size(), "from", from.getName()));
            Map<String, Object> details = new HashMap<>(ref("from", from));
            details.putAll(ref("to", to));
            activity.recordMany(SubjectType.CONTACT, moving, MOVED_BETWEEN_LISTS, details);
            publishMembers(from, "contactsRemoved", moving.size());
            if (!toAdd.isEmpty()) {
                publishMembers(to, "contactsAdded", toAdd.size());
            }
        }
        return new MoveResult(moving.size(), moving.size() - toAdd.size(), wanted.size() - moving.size());
    }

    // ---- helpers

    private void put(ContactList l, Collection<UUID> contactIds, MemberSource source) {
        if (!contactIds.isEmpty()) {
            members.add(
                    l.getId(),
                    contactIds,
                    contactOwner(),
                    Instant.now(clock),
                    ActorContext.currentOrSystem(),
                    source.name());
        }
    }

    private List<UUID> onList(UUID listId, Collection<UUID> contactIds) {
        return contactIds.isEmpty() ? List.of() : members.onList(listId, contactIds);
    }

    /** The creator the caller's contacts are limited to, or null for all; without contact access, refused. */
    private static UUID contactOwner() {
        if (!MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission(ListAccess.CONTACT_VIEW))
                .orElse(false)) {
            throw new PermissionDeniedException("Seeing contacts is needed to change who is on a list");
        }
        return ListAccess.ownerFilter(ListAccess.CONTACT_VIEW).orElse(null);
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

    private static Map<String, Object> ref(String prefix, ContactList l) {
        return Map.of(prefix, l.getName(), prefix + "Id", l.getId().toString());
    }

    private void publishMembers(ContactList l, String what, int count) {
        publish(
                AuditAction.UPDATE,
                l.getId(),
                Map.of(what, new FieldChange(null, count)),
                ActorContext.currentOrSystem(),
                ActorContext.currentName().orElse("Someone"));
    }

    private void publish(AuditAction action, UUID id, Map<String, FieldChange> changes, UUID actor, String name) {
        audit.publish(new AuditEvent(
                UuidV7.generate(),
                action,
                "ContactList",
                id.toString(),
                actor,
                TraceIds.current(),
                Instant.now(clock),
                changes,
                name));
    }

    private Specification<ContactList> spec(PageQuery query) {
        List<Specification<ContactList>> parts = new ArrayList<>();
        ListAccess.ownerFilter(ListAccess.VIEW)
                .ifPresent(me -> parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), me)));
        for (FilterCriterion f : query.filters()) {
            List<UUID> owners;
            try {
                owners = f.values().stream()
                        .map(String::trim)
                        .map(UUID::fromString)
                        .toList();
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(
                        ErrorCodes.INVALID_QUERY,
                        "invalid value for '" + f.field() + "'",
                        List.of(new ApiFieldError(
                                f.field(), "INVALID_VALUE", "invalid value for '" + f.field() + "'")));
            }
            parts.add((root, cq, cb) -> root.get("createdBy").in(owners));
        }
        query.search()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .ifPresent(text -> parts.add((root, cq, cb) ->
                        cb.like(cb.lower(root.get("name")), "%" + escape(text.toLowerCase(Locale.ROOT)) + "%", '\\')));
        return Specification.allOf(parts);
    }

    private Map<UUID, ListCount> counts(List<UUID> ids) {
        Map<UUID, ListCount> out = new HashMap<>();
        if (!ids.isEmpty()) {
            members.countPerList(ids).forEach(c -> out.put(c.getListId(), c));
        }
        return out;
    }

    private ContactList find(UUID id, String permission) {
        return ListAccess.check(lists.findById(id).orElseThrow(() -> NotFoundException.of("List")), permission);
    }

    /** No other list of {@code owner} has this name (names are unique per person). */
    private void nameFree(String name, UUID self, UUID owner) {
        lists.findByName(name, owner)
                .filter(other -> !other.getId().equals(self))
                .ifPresent(other -> {
                    throw new ConflictException("LIST_NAME_TAKEN", "There is already a list called " + name);
                });
    }

    private ListView view(ContactList l) {
        ListCount n = counts(List.of(l.getId())).get(l.getId());
        return new ListView(
                l.getId(),
                l.getName(),
                l.getDescription(),
                n == null ? 0 : n.getContacts(),
                n == null ? 0 : n.getSubscribed(),
                l.getCreatedBy(),
                l.getOwnerName(),
                l.getCreatedAt(),
                l.getUpdatedAt(),
                l.getVersion() == null ? 0 : l.getVersion());
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the list a name");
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
