package com.mailpilot.audience.bulk.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.bulk.application.BulkViews.BulkInput;
import com.mailpilot.audience.bulk.application.BulkViews.BulkView;
import com.mailpilot.audience.bulk.domain.BulkAction;
import com.mailpilot.audience.bulk.domain.BulkActionRepository;
import com.mailpilot.audience.bulk.domain.BulkActionType;
import com.mailpilot.audience.contact.application.ContactBulk;
import com.mailpilot.audience.contact.application.ContactExporter;
import com.mailpilot.audience.contact.application.ContactExporter.Criteria;
import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.exporting.application.ExportService;
import com.mailpilot.audience.group.application.GroupService;
import com.mailpilot.audience.list.application.ListService;
import com.mailpilot.audience.tag.domain.Tag;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.PageQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts bulk actions: checks the action once, fixes the contacts it works on (chosen ones, or every
 * contact the contact list's filters find, up to {@link #MAX_CONTACTS}), and records it. Up to
 * {@link #AT_ONCE} contacts are changed in the request; larger actions run in the background. One
 * waiting or running action per person.
 */
@Service
public class BulkService {

    public static final int AT_ONCE = 1000;
    public static final int MAX_CONTACTS = 100_000;
    static final int MAX_CHOSEN = 1000;

    static final String BULK = "audience.contact.bulk_update";
    static final String VIEW = "audience.contact.view";
    static final String DELETE = "audience.contact.delete";
    static final String ASSIGN = "audience.contact.assign";
    static final String LIST_UPDATE = "audience.list.update";
    static final String GROUP_UPDATE = "audience.group.update";
    static final String SUPPRESS = "deliverability.suppression.create";

    /** Where in the params the starter's contact scope is kept (their id, or absent for all). */
    static final String SCOPE = "scope";

    private final BulkActionRepository bulks;
    private final ContactExporter exporter;
    private final ContactBulk contacts;
    private final ExportService exports;
    private final ListService lists;
    private final GroupService groups;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public BulkService(
            BulkActionRepository bulks,
            ContactExporter exporter,
            ContactBulk contacts,
            ExportService exports,
            ListService lists,
            GroupService groups,
            JdbcTemplate jdbc,
            ObjectMapper json,
            Clock clock) {
        this.bulks = bulks;
        this.exporter = exporter;
        this.contacts = contacts;
        this.exports = exports;
        this.lists = lists;
        this.groups = groups;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** An action checked and put into words. */
    private record Prepared(Map<String, Object> params, String description) {}

    @Transactional
    public BulkView start(BulkInput in, PageQuery query, List<CustomFilter> custom) {
        MailPilotPrincipal me = me();
        BulkActionType type = type(in.action());
        allowed(me, type);
        Prepared p = prepare(type, in.params() == null ? Map.of() : in.params());

        List<UUID> chosen = in.contactIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(in.contactIds()));
        if (chosen.size() > MAX_CHOSEN) {
            throw rule("TOO_MANY_CHOSEN", "contactIds", "Choose at most 1,000 contacts, or use all that match");
        }
        UUID scope = scope(me, type);
        Criteria criteria = new Criteria(
                chosen.isEmpty() ? query.filters() : List.of(),
                chosen.isEmpty() ? query.q() : null,
                chosen.isEmpty() ? custom : List.of(),
                chosen,
                scope);
        long count = exporter.count(criteria);
        if (count == 0) {
            throw rule("NOTHING_SELECTED", "contacts", "No contacts match; there is nothing to change");
        }
        if (count > MAX_CONTACTS) {
            throw rule(
                    "TOO_MANY_CONTACTS",
                    "contacts",
                    String.format(
                            Locale.ROOT,
                            "%,d contacts match; one bulk action changes at most %,d. Narrow the filters",
                            count,
                            MAX_CONTACTS));
        }
        if (bulks.hasOpen(me.userId())) {
            throw new ConflictException(
                    "BULK_ACTION_RUNNING", "Your last bulk action is still running; wait for it or stop it first");
        }

        List<UUID> ids = contactIds(criteria, count);
        Map<String, Object> params = new LinkedHashMap<>(p.params());
        if (scope != null) {
            params.put(SCOPE, scope.toString());
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> actor = json.convertValue(me, Map.class);
        Instant now = Instant.now(clock);
        UUID id = UuidV7.generate();
        bulks.saveAndFlush(BulkAction.queued(
                id,
                type,
                params,
                clip(p.description(), 500),
                clip(exports.describe(criteria, ids.size()), 300),
                ids.size(),
                actor,
                me.userId(),
                ExportService.displayName(me),
                me.email(),
                ids.size() > AT_ONCE,
                now));
        saveTargets(id, ids);
        return view(bulks.findById(id).orElseThrow());
    }

    @Transactional(readOnly = true)
    public Page<BulkView> history(int page, int size) {
        return bulks.history(ownerFilter().orElse(null), PageRequest.of(page, size))
                .map(BulkService::view);
    }

    @Transactional(readOnly = true)
    public BulkView get(UUID id) {
        return view(find(id));
    }

    /** Stops a waiting or running action after its current batch; what is done stays done. */
    @Transactional
    public BulkView cancel(UUID id) {
        BulkAction b = find(id);
        if (bulks.requestCancel(b.getId()) == 0) {
            throw new ConflictException("BULK_ACTION_OVER", "This bulk action has already ended");
        }
        return view(find(id));
    }

    /** The ids of the matching contacts, in id order, at most {@link #MAX_CONTACTS}. */
    private List<UUID> contactIds(Criteria criteria, long count) {
        List<UUID> ids = new ArrayList<>((int) count);
        UUID after = null;
        while (ids.size() < MAX_CONTACTS) {
            List<UUID> page = exporter.ids(criteria, after, 5000);
            ids.addAll(page);
            if (page.size() < 5000) {
                break;
            }
            after = page.getLast();
        }
        return ids.size() > MAX_CONTACTS ? ids.subList(0, MAX_CONTACTS) : ids;
    }

    private void saveTargets(UUID id, List<UUID> ids) {
        List<Integer> positions =
                java.util.stream.IntStream.range(0, ids.size()).boxed().toList();
        jdbc.batchUpdate(
                "insert into contact_bulk_target (bulk_id, position, contact_id) values (?, ?, ?)",
                positions,
                1000,
                (ps, i) -> {
                    ps.setObject(1, id);
                    ps.setInt(2, i);
                    ps.setObject(3, ids.get(i));
                });
    }

    // ---- checks

    private static BulkActionType type(String action) {
        try {
            return BulkActionType.valueOf(action == null ? "" : action.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("UNKNOWN_ACTION", "action", "There is no bulk action " + action);
        }
    }

    private static void allowed(MailPilotPrincipal me, BulkActionType type) {
        require(me, VIEW, "Changing contacts in bulk needs permission to see them");
        switch (type) {
            case DELETE -> require(me, DELETE, "Deleting contacts needs permission to delete them");
            case OWNER -> require(me, ASSIGN, "Giving contacts to someone else needs permission to change owners");
            case SUPPRESS ->
                require(me, SUPPRESS, "Suppressing contacts needs permission to add to the suppression list");
            case ADD_TO_LIST, REMOVE_FROM_LIST, MOVE_TO_LIST ->
                require(me, LIST_UPDATE, "Changing who is on a list needs permission to edit lists");
            case ADD_TO_GROUP, REMOVE_FROM_GROUP, MOVE_TO_GROUP ->
                require(me, GROUP_UPDATE, "Changing who is in a group needs permission to edit groups");
            default -> {
                // the bulk permission, checked by the controller, is enough
            }
        }
    }

    /** The only creator whose contacts the action reaches, or null for all. */
    private static UUID scope(MailPilotPrincipal me, BulkActionType type) {
        boolean own = me.ownRecordsOnly(VIEW)
                || me.ownRecordsOnly(BULK)
                || (type == BulkActionType.DELETE && me.ownRecordsOnly(DELETE));
        return own ? me.userId() : null;
    }

    // Checkstyle MethodLength: one switch over every bulk action type; splitting it would scatter each action's checks.
    @SuppressWarnings("checkstyle:MethodLength")
    private Prepared prepare(BulkActionType type, Map<String, Object> raw) {
        Map<String, Object> p = new LinkedHashMap<>();
        return switch (type) {
            case STATUS -> {
                String reason = text(raw.get("reason"));
                ContactStatus to = contacts.checkStatus(text(raw.get("status")), reason, bool(raw.get("consent")));
                p.put("status", to.name());
                p.put("reason", reason.trim());
                yield new Prepared(
                        p, (to == ContactStatus.SUBSCRIBED ? "Subscribe" : "Unsubscribe") + ": " + reason.trim());
            }
            case ADD_TAGS, REMOVE_TAGS -> {
                List<Tag> tags = contacts.checkTags(uuids(raw.get("tagIds"), "params.tagIds"));
                p.put("tagIds", tags.stream().map(t -> t.getId().toString()).toList());
                String names = tags.stream()
                        .map(Tag::getName)
                        .sorted(String.CASE_INSENSITIVE_ORDER)
                        .collect(Collectors.joining(", "));
                String verb = type == BulkActionType.ADD_TAGS ? "Add" : "Remove";
                yield new Prepared(p, verb + (tags.size() == 1 ? " tag " : " tags ") + names);
            }
            case SET_FIELD -> {
                String field = text(raw.get("field"));
                String label = contacts.fieldLabel(field);
                Object value = contacts.checkFieldValue(field, raw.get("value"));
                p.put("field", field);
                p.put("value", value instanceof LocalDate d ? d.toString() : value);
                yield new Prepared(
                        p, value == null ? "Clear " + label : "Set " + label + " to “" + valueText(value) + "”");
            }
            case OWNER -> {
                UUID owner = uuid(raw.get("ownerId"), "params.ownerId");
                String name = text(raw.get("ownerName"));
                if (name == null || name.isBlank()) {
                    throw rule("OWNER_REQUIRED", "params.ownerName", "Choose the person to give the contacts to");
                }
                p.put("ownerId", owner.toString());
                p.put("ownerName", clip(name.trim(), 200));
                yield new Prepared(p, "Give to " + clip(name.trim(), 200));
            }
            case DELETE -> new Prepared(p, "Delete");
            case SUPPRESS -> {
                SuppressionReason reason = suppressionReason(text(raw.get("reason")));
                String note = text(raw.get("note"));
                p.put("reason", reason.name());
                if (note != null && !note.isBlank()) {
                    p.put("note", clip(note.trim(), 500));
                }
                yield new Prepared(
                        p,
                        "Suppress (" + reason.label() + ")"
                                + (note == null || note.isBlank() ? "" : ": " + clip(note.trim(), 200)));
            }
            case ADD_TO_LIST, REMOVE_FROM_LIST -> {
                UUID list = uuid(raw.get("listId"), "params.listId");
                String name = lists.editableName(list);
                p.put("listId", list.toString());
                yield new Prepared(p, (type == BulkActionType.ADD_TO_LIST ? "Add to list " : "Take off list ") + name);
            }
            case MOVE_TO_LIST -> {
                UUID from = uuid(raw.get("fromListId"), "params.fromListId");
                UUID to = uuid(raw.get("toListId"), "params.toListId");
                if (from.equals(to)) {
                    throw rule("SAME_LIST", "params.toListId", "Choose another list to move the contacts to");
                }
                String fromName = lists.editableName(from);
                String toName = lists.editableName(to);
                p.put("fromListId", from.toString());
                p.put("toListId", to.toString());
                yield new Prepared(p, "Move from list " + fromName + " to list " + toName);
            }
            case ADD_TO_GROUP, REMOVE_FROM_GROUP -> {
                UUID group = uuid(raw.get("groupId"), "params.groupId");
                String name = groups.editableName(group);
                p.put("groupId", group.toString());
                yield new Prepared(
                        p, (type == BulkActionType.ADD_TO_GROUP ? "Add to group " : "Take out of group ") + name);
            }
            case MOVE_TO_GROUP -> {
                UUID from = uuid(raw.get("fromGroupId"), "params.fromGroupId");
                UUID to = uuid(raw.get("toGroupId"), "params.toGroupId");
                if (from.equals(to)) {
                    throw rule("SAME_GROUP", "params.toGroupId", "Choose another group to move the contacts to");
                }
                String fromName = groups.editableName(from);
                String toName = groups.editableName(to);
                p.put("fromGroupId", from.toString());
                p.put("toGroupId", to.toString());
                yield new Prepared(p, "Move from group " + fromName + " to group " + toName);
            }
        };
    }

    // ---- helpers

    private BulkAction find(UUID id) {
        BulkAction b = bulks.findById(id).orElseThrow(() -> NotFoundException.of("Bulk action"));
        ownerFilter().ifPresent(me -> {
            if (!me.equals(b.getCreatedBy())) {
                throw NotFoundException.of("Bulk action");
            }
        });
        return b;
    }

    /** People whose bulk permission covers only their own contacts see only their own actions. */
    private static Optional<UUID> ownerFilter() {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(BULK) || u.ownRecordsOnly(VIEW))
                .map(MailPilotPrincipal::userId);
    }

    static BulkView view(BulkAction b) {
        return new BulkView(
                b.getId(),
                b.getAction().name(),
                b.getDescription(),
                b.getSelection(),
                b.getStatus().name(),
                b.getTotalCount(),
                b.getNextPosition(),
                b.getChangedCount(),
                b.getSkippedCount(),
                b.getMessage(),
                b.isCancelRequested(),
                b.getCreatedBy(),
                b.getOwnerName(),
                b.getCreatedAt(),
                b.getStartedAt(),
                b.getFinishedAt());
    }

    private static SuppressionReason suppressionReason(String raw) {
        if (raw == null || raw.isBlank()) {
            return SuppressionReason.MANUAL;
        }
        try {
            return SuppressionReason.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule(
                    "INVALID_REASON", "params.reason", "Choose hard bounce, spam complaint, invalid address or manual");
        }
    }

    private static void require(MailPilotPrincipal me, String permission, String why) {
        if (!me.hasPermission(permission)) {
            throw new PermissionDeniedException(why);
        }
    }

    private static MailPilotPrincipal me() {
        return MailPilotSecurity.currentUser()
                .orElseThrow(() -> new PermissionDeniedException("Sign in to change contacts"));
    }

    private static String text(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static boolean bool(Object o) {
        return o instanceof Boolean b ? b : "true".equalsIgnoreCase(String.valueOf(o));
    }

    private static String valueText(Object value) {
        if (value instanceof Boolean b) {
            return b ? "Yes" : "No";
        }
        return clip(String.valueOf(value), 100);
    }

    private static UUID uuid(Object o, String field) {
        try {
            if (o != null) {
                return UUID.fromString(String.valueOf(o));
            }
        } catch (IllegalArgumentException e) {
            // reported below
        }
        throw rule("INVALID_ID", field, "Choose what the contacts should go to");
    }

    private static List<UUID> uuids(Object o, String field) {
        if (!(o instanceof List<?> list)) {
            throw rule("NO_TAGS", field, "Choose at least one tag");
        }
        List<UUID> out = new ArrayList<>();
        for (Object item : list) {
            out.add(uuid(item, field));
        }
        return out;
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
