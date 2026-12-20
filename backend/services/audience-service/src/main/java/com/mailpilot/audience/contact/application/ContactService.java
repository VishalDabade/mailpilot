package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.application.ContactViews.ContactInput;
import com.mailpilot.audience.contact.application.ContactViews.ContactRow;
import com.mailpilot.audience.contact.application.ContactViews.ContactView;
import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.contact.application.ContactViews.DeletedContact;
import com.mailpilot.audience.contact.application.ContactViews.FilterOptions;
import com.mailpilot.audience.contact.application.ContactViews.GroupRef;
import com.mailpilot.audience.contact.application.ContactViews.ListRef;
import com.mailpilot.audience.contact.application.ContactViews.Owner;
import com.mailpilot.audience.contact.application.ContactViews.RestoreResult;
import com.mailpilot.audience.contact.application.ContactViews.StatusChangeView;
import com.mailpilot.audience.contact.application.ContactViews.TagRef;
import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.audience.contact.domain.ContactRepository;
import com.mailpilot.audience.contact.domain.ContactSource;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.contact.domain.ContactTag;
import com.mailpilot.audience.contact.domain.ContactTagRepository;
import com.mailpilot.audience.contact.domain.StatusChange;
import com.mailpilot.audience.contact.domain.StatusChangeRepository;
import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.audience.field.application.CustomValues;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.group.domain.GroupMemberRepository;
import com.mailpilot.audience.list.domain.ListMemberRepository;
import com.mailpilot.audience.tag.domain.Tag;
import com.mailpilot.audience.tag.domain.TagRepository;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import jakarta.persistence.EntityManager;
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
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contacts: add, look up, change, tag, change status, delete and restore. Every change is audited and
 * written to the contact's activity timeline in the same transaction.
 */
@Service
public class ContactService {

    /** Activity types written here; the screens name them. */
    static final String CREATED = "CREATED";

    static final String UPDATED = "UPDATED";
    static final String STATUS_CHANGED = "STATUS_CHANGED";
    static final String TAGGED = "TAGGED";
    static final String UNTAGGED = "UNTAGGED";
    static final String DELETED = "DELETED";
    static final String RESTORED = "RESTORED";

    private final ContactRepository contacts;
    private final ContactTagRepository contactTags;
    private final StatusChangeRepository statusChanges;
    private final CustomFieldRepository fields;
    private final TagRepository tags;
    private final ListMemberRepository listMembers;
    private final GroupMemberRepository groupMembers;
    private final ActivityLog activity;
    private final AuditEventPublisher audit;
    private final AudienceProperties props;
    private final Clock clock;
    private final ContactFormService form;
    private final Suppressions suppressions;
    private final EntityManager em;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ContactService(
            ContactRepository contacts,
            ContactTagRepository contactTags,
            StatusChangeRepository statusChanges,
            CustomFieldRepository fields,
            TagRepository tags,
            ListMemberRepository listMembers,
            GroupMemberRepository groupMembers,
            ActivityLog activity,
            AuditEventPublisher audit,
            AudienceProperties props,
            Clock clock,
            ContactFormService form,
            Suppressions suppressions,
            EntityManager em) {
        this.form = form;
        this.suppressions = suppressions;
        this.em = em;
        this.contacts = contacts;
        this.contactTags = contactTags;
        this.statusChanges = statusChanges;
        this.fields = fields;
        this.tags = tags;
        this.listMembers = listMembers;
        this.groupMembers = groupMembers;
        this.activity = activity;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    // ---- reading

    @Transactional(readOnly = true)
    public Page<ContactRow> list(PageQuery query, List<CustomFilter> custom) {
        Map<String, CustomField> byKey = new HashMap<>();
        fields.findAll().forEach(f -> byKey.put(f.getKey(), f));
        Page<Contact> page = contacts.findAll(
                ContactSpecifications.of(query, custom, byKey, ContactAccess.ownerFilter(ContactAccess.VIEW)),
                query.toPageable());
        Map<UUID, List<TagRef>> tagsOf =
                tagsOf(page.getContent().stream().map(Contact::getId).toList());
        return page.map(c -> new ContactRow(
                c.getId(),
                c.getEmail(),
                c.getFirstName(),
                c.getLastName(),
                c.getPhone(),
                c.getCompany(),
                c.getJobTitle(),
                c.getCountry(),
                c.getState(),
                c.getCity(),
                c.getStatus().name(),
                tagsOf.getOrDefault(c.getId(), List.of()),
                c.getCustom(),
                c.getCreatedBy(),
                c.getOwnerName(),
                c.getCreatedAt(),
                c.getUpdatedAt()));
    }

    @Transactional(readOnly = true)
    public ContactView get(UUID id) {
        return view(find(id, ContactAccess.VIEW));
    }

    @Transactional(readOnly = true)
    public FilterOptions filterOptions() {
        List<Owner> owners = ContactAccess.ownerFilter(ContactAccess.VIEW)
                .map(me -> List.of(new Owner(
                        me, MailPilotSecurity.currentUser().map(u -> u.name()).orElse("You"))))
                .orElseGet(() -> contacts.owners().stream()
                        .map(o -> new Owner(o.getId(), o.getName()))
                        .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
                        .toList());
        return new FilterOptions(
                List.of(java.util.Arrays.stream(ContactStatus.values())
                        .map(Enum::name)
                        .toArray(String[]::new)),
                contacts.usedCountries(),
                owners,
                tags.findAllByOrderByNameAsc().stream()
                        .map(t -> new TagRef(t.getId(), t.getName(), t.getColor()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public List<StatusChangeView> statusHistory(UUID id) {
        find(id, ContactAccess.VIEW);
        return statusChanges.findAllByContactIdOrderByChangedAtDescIdDesc(id).stream()
                .map(s -> new StatusChangeView(
                        s.getId(),
                        s.getFromStatus() == null ? null : s.getFromStatus().name(),
                        s.getToStatus().name(),
                        s.getReason(),
                        s.getChangedAt(),
                        s.getChangedByName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ActivityPage activity(UUID id, UUID before, int size) {
        find(id, ContactAccess.VIEW);
        return activity.page(SubjectType.CONTACT, id, before, size);
    }

    // ---- changing

    /**
     * Adds a contact by hand. Subscribed needs the person's confirmation that the contact agreed to
     * receive email; Unsubscribed is the only other status allowed.
     */
    @Transactional
    public ContactView create(ContactInput in, String status, boolean consent, List<UUID> tagIds) {
        ContactStatus initial = status == null || status.isBlank() ? ContactStatus.SUBSCRIBED : parseStatus(status);
        if (!ContactStatus.SET_BY_HAND.contains(initial)) {
            throw rule("STATUS_NOT_SETTABLE", "status", "A new contact is either subscribed or unsubscribed");
        }
        if (initial == ContactStatus.SUBSCRIBED && !consent) {
            throw rule("CONSENT_REQUIRED", "consent", "Confirm that this person agreed to receive email from you");
        }
        List<ApiFieldError> errors = new ArrayList<>();
        Contact.Details details = ContactRules.details(in, errors);
        ContactRules.required(details, form.requiredStandard(), errors);
        Map<String, Object> custom = CustomValues.check(fields.findAll(), in.custom(), errors);
        List<Tag> chosen = tags(tagIds, errors);
        failOn(errors);
        emailFree(details.email(), null, ActorContext.currentOrSystem(), ContactAccess.CREATE);

        Instant now = Instant.now(clock);
        Contact c = Contact.create(
                details,
                initial,
                ContactSource.MANUAL,
                initial == ContactStatus.SUBSCRIBED ? now : null,
                ActorContext.currentName().orElse("Someone"));
        c.replaceCustom(custom);
        contacts.saveAndFlush(c);
        statusChanges.save(new StatusChange(c.getId(), null, initial, "Added by hand", now, actor(), actorName()));
        for (Tag t : chosen) {
            contactTags.save(new ContactTag(c.getId(), t.getId(), now, actor()));
        }
        activity.record(SubjectType.CONTACT, c.getId(), CREATED, now, Map.of("source", ContactSource.MANUAL.name()));
        if (!chosen.isEmpty()) {
            activity.record(SubjectType.CONTACT, c.getId(), TAGGED, now, Map.of("tags", names(chosen)));
        }
        contactTags.flush();
        keepSuppressed(c);
        return view(c);
    }

    /** A contact whose address is on the suppression list gets the status the list calls for. */
    private void keepSuppressed(Contact c) {
        if (suppressions.enforce(List.of(c.getEmail())) > 0) {
            em.refresh(c);
        }
    }

    /** Changes the attributes and custom values; not the status or the tags. */
    @Transactional
    public ContactView update(UUID id, long expectedVersion, ContactInput in) {
        Contact c = find(id, ContactAccess.UPDATE);
        if (!Objects.equals(c.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this contact; reload and try again");
        }
        List<ApiFieldError> errors = new ArrayList<>();
        Contact.Details details = ContactRules.details(in, errors);
        ContactRules.required(details, form.requiredStandard(), errors);
        Map<String, Object> custom = CustomValues.check(fields.findAll(), in.custom(), errors);
        failOn(errors);
        if (!details.email().equalsIgnoreCase(c.getEmail())) {
            emailFree(details.email(), id, c.getCreatedBy(), ContactAccess.UPDATE);
        }
        List<String> changed = new ArrayList<>(c.update(details));
        c.replaceCustom(custom).forEach(key -> changed.add("custom:" + key));
        if (!changed.isEmpty()) {
            contacts.saveAndFlush(c);
            activity.record(SubjectType.CONTACT, id, UPDATED, Map.of("fields", changed));
            if (changed.contains("email")) {
                keepSuppressed(c);
            }
        }
        return view(c);
    }

    /**
     * A status change by hand: only between Subscribed and Unsubscribed, with a reason. Subscribing
     * again needs the person's confirmation of consent. Bounced, complained, suppressed and pending
     * contacts are changed by MailPilot only.
     */
    @Transactional
    public ContactView changeStatus(UUID id, String status, String reason, boolean consent) {
        Contact c = find(id, ContactAccess.UPDATE);
        ContactStatus to = parseStatus(status);
        if (!ContactStatus.SET_BY_HAND.contains(to)) {
            throw rule("STATUS_NOT_SETTABLE", "status", "Only subscribed and unsubscribed can be set by hand");
        }
        if (!ContactStatus.SET_BY_HAND.contains(c.getStatus())) {
            throw rule(
                    "STATUS_LOCKED",
                    "status",
                    "This contact is " + c.getStatus().name().toLowerCase(Locale.ROOT)
                            + "; MailPilot sets that status and it cannot be changed by hand");
        }
        if (to == c.getStatus()) {
            throw rule(
                    "STATUS_UNCHANGED",
                    "status",
                    "The contact is already " + to.name().toLowerCase(Locale.ROOT));
        }
        if (to == ContactStatus.SUBSCRIBED && !consent) {
            throw rule("CONSENT_REQUIRED", "consent", "Confirm that this person agreed to receive email again");
        }
        Instant now = Instant.now(clock);
        ContactStatus from = c.getStatus();
        c.changeStatus(to, now, to == ContactStatus.SUBSCRIBED ? now : null);
        contacts.saveAndFlush(c);
        statusChanges.save(new StatusChange(id, from, to, reason.trim(), now, actor(), actorName()));
        activity.record(
                SubjectType.CONTACT,
                id,
                STATUS_CHANGED,
                now,
                Map.of("from", from.name(), "to", to.name(), "reason", reason.trim()));
        return view(c);
    }

    /** What an unsubscribe link did. */
    public enum Unsubscribed {
        UNSUBSCRIBED,
        ALREADY,
        NOT_FOUND
    }

    /**
     * The contact pressed the unsubscribe link of a campaign email (D-04): Subscribed becomes Unsubscribed,
     * with the reason and the timeline entry. Other statuses stay (they already receive nothing).
     */
    @Transactional
    public Unsubscribed unsubscribeByLink(UUID id, UUID campaignId) {
        Contact c = contacts.findById(id).filter(k -> k.getDeletedAt() == null).orElse(null);
        if (c == null) {
            return Unsubscribed.NOT_FOUND;
        }
        if (c.getStatus() != ContactStatus.SUBSCRIBED) {
            return Unsubscribed.ALREADY;
        }
        Instant now = Instant.now(clock);
        String reason = "Unsubscribed with the unsubscribe link in a campaign email";
        c.changeStatus(ContactStatus.UNSUBSCRIBED, now, null);
        contacts.saveAndFlush(c);
        statusChanges.save(new StatusChange(
                id,
                ContactStatus.SUBSCRIBED,
                ContactStatus.UNSUBSCRIBED,
                reason,
                now,
                ActorContext.SYSTEM,
                "The contact"));
        activity.record(
                SubjectType.CONTACT,
                id,
                STATUS_CHANGED,
                now,
                Map.of(
                        "from",
                        ContactStatus.SUBSCRIBED.name(),
                        "to",
                        ContactStatus.UNSUBSCRIBED.name(),
                        "reason",
                        reason,
                        "campaignId",
                        String.valueOf(campaignId)));
        return Unsubscribed.UNSUBSCRIBED;
    }

    /** Gives the contact exactly these tags. */
    @Transactional
    public ContactView setTags(UUID id, List<UUID> tagIds) {
        Contact c = find(id, ContactAccess.UPDATE);
        List<ApiFieldError> errors = new ArrayList<>();
        List<Tag> wanted = tags(tagIds, errors);
        failOn(errors);
        Set<UUID> current = contactTags.findAllForContacts(List.of(id)).stream()
                .map(ContactTag::tagId)
                .collect(Collectors.toSet());
        Set<UUID> wantedIds = wanted.stream().map(Tag::getId).collect(Collectors.toSet());
        List<Tag> added =
                wanted.stream().filter(t -> !current.contains(t.getId())).toList();
        Set<UUID> removedIds = new LinkedHashSet<>(current);
        removedIds.removeAll(wantedIds);
        Instant now = Instant.now(clock);
        added.forEach(t -> contactTags.save(new ContactTag(id, t.getId(), now, actor())));
        if (!removedIds.isEmpty()) {
            contactTags.remove(id, removedIds);
        }
        if (!added.isEmpty()) {
            activity.record(SubjectType.CONTACT, id, TAGGED, now, Map.of("tags", names(added)));
        }
        if (!removedIds.isEmpty()) {
            activity.record(
                    SubjectType.CONTACT, id, UNTAGGED, now, Map.of("tags", names(tags.findAllById(removedIds))));
        }
        contactTags.flush();
        return view(c);
    }

    /** Deleted contacts can be restored for {@code deleted-kept-for}, then are removed for good. */
    @Transactional
    public void delete(UUID id) {
        Contact c = find(id, ContactAccess.DELETE);
        c.markDeleted(Instant.now(clock));
        contacts.saveAndFlush(c);
        activity.record(SubjectType.CONTACT, id, DELETED, Map.of());
    }

    @Transactional
    public ContactView restore(UUID id) {
        Contact c = contacts.findDeleted(id).orElseThrow(() -> NotFoundException.of("Contact"));
        ContactAccess.check(c, ContactAccess.DELETE);
        if (clash(c.getEmail(), id, c.getCreatedBy(), ContactAccess.DELETE)) {
            throw new ConflictException(
                    "CONTACT_EMAIL_TAKEN",
                    "Another contact now has " + c.getEmail() + "; change or delete that one first");
        }
        c.restore();
        contacts.saveAndFlush(c);
        activity.record(SubjectType.CONTACT, id, RESTORED, Map.of());
        keepSuppressed(c);
        return view(c);
    }

    /**
     * Restores up to 1,000 deleted contacts. Those whose address another live contact now has stay
     * deleted (conflicts); unknown ones and those out of reach are skipped.
     */
    @Transactional
    public RestoreResult restoreMany(List<UUID> ids) {
        Set<UUID> wanted = new LinkedHashSet<>(ids == null ? List.of() : ids);
        wanted.remove(null);
        if (wanted.isEmpty()) {
            throw rule("NO_CONTACTS", "contactIds", "Choose at least one contact");
        }
        if (wanted.size() > 1000) {
            throw rule("TOO_MANY_CONTACTS", "contactIds", "At most 1000 contacts at a time");
        }
        int restored = 0;
        List<String> conflicts = new ArrayList<>();
        int skipped = 0;
        for (UUID id : wanted) {
            try {
                restore(id);
                restored++;
            } catch (ConflictException e) {
                contacts.findDeleted(id).ifPresent(c -> conflicts.add(c.getEmail()));
            } catch (NotFoundException | PermissionDeniedException e) {
                skipped++;
            }
        }
        return new RestoreResult(restored, conflicts, skipped);
    }

    @Transactional(readOnly = true)
    public Page<DeletedContact> deleted(int page, int size) {
        return contacts.findAllDeleted(
                        ContactAccess.ownerFilter(ContactAccess.DELETE).orElse(null), PageRequest.of(page, size))
                .map(c -> new DeletedContact(
                        c.getId(),
                        c.getEmail(),
                        ContactRules.fullName(c.getFirstName(), c.getLastName()),
                        c.getDeletedAt(),
                        c.getDeletedAt().plus(props.deletedKeptFor())));
    }

    /**
     * Removes contacts deleted longer ago than {@code deleted-kept-for}, with their tags, status
     * history and activity. Each removal is audited.
     *
     * @return contacts removed
     */
    @Transactional
    public int purgeDeleted() {
        List<UUID> ids = contacts.findDeletedBefore(Instant.now(clock).minus(props.deletedKeptFor()));
        if (ids.isEmpty()) {
            return 0;
        }
        activity.removeFor(SubjectType.CONTACT, ids);
        int removed = contacts.purge(ids);
        Instant now = Instant.now(clock);
        for (UUID id : ids) {
            audit.publish(new AuditEvent(
                    UuidV7.generate(),
                    AuditAction.DELETE,
                    "Contact",
                    id.toString(),
                    ActorContext.SYSTEM,
                    TraceIds.current(),
                    now,
                    Map.of(),
                    "MailPilot"));
        }
        return removed;
    }

    // ---- helpers

    private Contact find(UUID id, String permission) {
        return ContactAccess.check(
                contacts.findById(id).orElseThrow(() -> NotFoundException.of("Contact")), permission);
    }

    private void emailFree(String email, UUID self, UUID recordOwner, String permission) {
        if (clash(email, self, recordOwner, permission)) {
            throw new ConflictException("CONTACT_EMAIL_TAKEN", "There is already a contact with " + email);
        }
    }

    /**
     * Another live contact has the address. An address is unique per owner; people who see every contact (ALL
     * scope) also keep it unique across the company, as before. People limited to their own contacts (OWN)
     * clash only with their own, so another person's contacts are never revealed.
     */
    private boolean clash(String email, UUID self, UUID recordOwner, String permission) {
        boolean ownOnly = ContactAccess.ownerFilter(permission).isPresent();
        return contacts.findAllByEmail(email).stream()
                .filter(other -> !other.getId().equals(self))
                .anyMatch(other -> !ownOnly || other.getCreatedBy().equals(recordOwner));
    }

    private List<Tag> tags(Collection<UUID> ids, List<ApiFieldError> errors) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Set<UUID> wanted = new LinkedHashSet<>(ids);
        List<Tag> found = tags.findAllById(wanted);
        if (found.size() != wanted.size()) {
            errors.add(new ApiFieldError("tagIds", "UNKNOWN_TAG", "One of the tags no longer exists"));
        }
        return found;
    }

    private Map<UUID, List<TagRef>> tagsOf(List<UUID> contactIds) {
        if (contactIds.isEmpty()) {
            return Map.of();
        }
        List<ContactTag> links = contactTags.findAllForContacts(contactIds);
        Map<UUID, Tag> byId = new HashMap<>();
        tags.findAllById(links.stream().map(ContactTag::tagId).collect(Collectors.toSet()))
                .forEach(t -> byId.put(t.getId(), t));
        Map<UUID, List<TagRef>> out = new LinkedHashMap<>();
        for (ContactTag link : links) {
            Tag t = byId.get(link.tagId());
            if (t != null) {
                out.computeIfAbsent(link.contactId(), k -> new ArrayList<>())
                        .add(new TagRef(t.getId(), t.getName(), t.getColor()));
            }
        }
        out.values().forEach(list -> list.sort((a, b) -> a.name().compareToIgnoreCase(b.name())));
        return out;
    }

    /** The lists the caller may see that the contact is on; none without the right to see lists. */
    private List<ListRef> listsOf(UUID contactId) {
        boolean seesLists = MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission(ContactAccess.LIST_VIEW))
                .orElse(false);
        if (!seesLists) {
            return List.of();
        }
        return listMembers
                .listsOf(
                        contactId,
                        ContactAccess.ownerFilter(ContactAccess.LIST_VIEW).orElse(null))
                .stream()
                .map(l -> new ListRef(l.getId(), l.getName(), l.getAddedAt()))
                .toList();
    }

    /** The groups the caller may see that the contact is in; none without the right to see groups. */
    private List<GroupRef> groupsOf(UUID contactId) {
        boolean seesGroups = MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission(ContactAccess.GROUP_VIEW))
                .orElse(false);
        if (!seesGroups) {
            return List.of();
        }
        return groupMembers
                .groupsOf(
                        contactId,
                        ContactAccess.ownerFilter(ContactAccess.GROUP_VIEW).orElse(null))
                .stream()
                .map(g -> new GroupRef(g.getId(), g.getName(), g.getColor(), g.getAddedAt()))
                .toList();
    }

    private ContactView view(Contact c) {
        return new ContactView(
                c.getId(),
                c.getEmail(),
                c.getFirstName(),
                c.getLastName(),
                c.getPhone(),
                c.getCompany(),
                c.getJobTitle(),
                c.getCountry(),
                c.getState(),
                c.getCity(),
                c.getDateOfBirth(),
                c.getStatus().name(),
                c.getStatusChangedAt(),
                c.getSource().name(),
                c.getConsentAt(),
                tagsOf(List.of(c.getId())).getOrDefault(c.getId(), List.of()),
                listsOf(c.getId()),
                groupsOf(c.getId()),
                c.getCustom(),
                c.getCreatedBy(),
                c.getOwnerName(),
                c.getCreatedAt(),
                c.getUpdatedAt(),
                c.getVersion() == null ? 0 : c.getVersion());
    }

    private static List<String> names(Collection<Tag> list) {
        return list.stream()
                .map(Tag::getName)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    private static ContactStatus parseStatus(String value) {
        try {
            return ContactStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw rule("INVALID_STATUS", "status", "Unknown status");
        }
    }

    private static UUID actor() {
        return ActorContext.currentOrSystem();
    }

    private static String actorName() {
        return ActorContext.currentName().orElse("Someone");
    }

    private static void failOn(List<ApiFieldError> errors) {
        if (!errors.isEmpty()) {
            throw new BusinessRuleException(
                    ErrorCodes.VALIDATION_FAILED, errors.getFirst().message(), errors);
        }
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
