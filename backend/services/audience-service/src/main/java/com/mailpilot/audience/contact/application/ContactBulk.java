package com.mailpilot.audience.contact.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.application.ContactViews.ContactInput;
import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.audience.field.application.CustomValues;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.tag.domain.Tag;
import com.mailpilot.audience.tag.domain.TagRepository;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.id.UuidV7;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * One change for up to 1,000 contacts in a few statements: status, tags, one field, the owner, delete.
 * Only live contacts change, and when {@code owner} is given only contacts that person created (the
 * caller's scope); contacts already so are skipped. Every changed contact gets a timeline entry; the
 * caller writes one audit event for the whole action.
 */
@Service
public class ContactBulk {

    /** The built-in fields a bulk action may set, by key, with their column. Email is not one: it is unique. */
    static final Map<String, String> COLUMNS = Map.of(
            "firstName", "first_name",
            "lastName", "last_name",
            "phone", "phone",
            "company", "company",
            "jobTitle", "job_title",
            "country", "country",
            "state", "state",
            "city", "city",
            "dateOfBirth", "date_of_birth");

    static final String OWNER_CHANGED = "OWNER_CHANGED";

    /** @param changed contacts changed; @param skipped contacts already so, deleted, or out of reach */
    public record Outcome(int changed, int skipped) {}

    private final JdbcTemplate jdbc;
    private final ActivityLog activity;
    private final TagRepository tags;
    private final CustomFieldRepository fields;
    private final ContactFormService form;
    private final ObjectMapper json;
    private final Clock clock;
    private final Suppressions suppressions;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ContactBulk(
            JdbcTemplate jdbc,
            ActivityLog activity,
            TagRepository tags,
            CustomFieldRepository fields,
            ContactFormService form,
            ObjectMapper json,
            Clock clock,
            Suppressions suppressions) {
        this.suppressions = suppressions;
        this.jdbc = jdbc;
        this.activity = activity;
        this.tags = tags;
        this.fields = fields;
        this.form = form;
        this.json = json;
        this.clock = clock;
    }

    // ---- checks done once, before an action starts

    /** Subscribed or unsubscribed; subscribing needs consent. */
    public ContactStatus checkStatus(String status, String reason, boolean consent) {
        ContactStatus to;
        try {
            to = ContactStatus.valueOf(status == null ? "" : status.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("STATUS_NOT_SETTABLE", "params.status", "Choose subscribed or unsubscribed");
        }
        if (!ContactStatus.SET_BY_HAND.contains(to)) {
            throw rule("STATUS_NOT_SETTABLE", "params.status", "Only subscribed and unsubscribed can be set by hand");
        }
        if (reason == null || reason.isBlank()) {
            throw rule("REASON_REQUIRED", "params.reason", "Give a reason for the change");
        }
        if (reason.trim().length() > 500) {
            throw rule("TOO_LONG", "params.reason", "The reason can have at most 500 characters");
        }
        if (to == ContactStatus.SUBSCRIBED && !consent) {
            throw rule("CONSENT_REQUIRED", "params.consent", "Confirm that these people agreed to receive email");
        }
        return to;
    }

    /** The tags, all of which must exist. */
    public List<Tag> checkTags(Collection<UUID> tagIds) {
        Set<UUID> wanted = new LinkedHashSet<>(tagIds == null ? List.of() : tagIds);
        wanted.remove(null);
        if (wanted.isEmpty()) {
            throw rule("NO_TAGS", "params.tagIds", "Choose at least one tag");
        }
        if (wanted.size() > 50) {
            throw rule("TOO_MANY_TAGS", "params.tagIds", "Choose at most 50 tags");
        }
        List<Tag> found = tags.findAllById(wanted);
        if (found.size() != wanted.size()) {
            throw rule("UNKNOWN_TAG", "params.tagIds", "One of the tags no longer exists");
        }
        return found;
    }

    /** The field's label, for descriptions; refuses unknown fields and email. */
    public String fieldLabel(String key) {
        if (key != null && key.startsWith(ContactImporter.CUSTOM)) {
            return customField(key).getLabel();
        }
        if (key == null || !COLUMNS.containsKey(key)) {
            throw rule("UNKNOWN_FIELD", "params.field", "Choose a field that can be set for many contacts");
        }
        return ContactFormService.LABELS.get(key);
    }

    /**
     * The value to store, checked like the contact form checks it; null clears the field, which a
     * required field refuses.
     */
    public Object checkFieldValue(String key, Object raw) {
        String label = fieldLabel(key);
        boolean blank = raw == null || String.valueOf(raw).isBlank();
        if (key.startsWith(ContactImporter.CUSTOM)) {
            CustomField f = customField(key);
            if (blank) {
                if (f.isRequired()) {
                    throw rule("FIELD_REQUIRED", "params.value", label + " is required, so it cannot be cleared");
                }
                return null;
            }
            List<ApiFieldError> errors = new ArrayList<>();
            Map<String, Object> checked = CustomValues.check(List.of(f), Map.of(f.getKey(), raw), errors);
            failOn(errors);
            return checked.get(f.getKey());
        }
        if (blank) {
            if (form.requiredStandard().contains(key)) {
                throw rule("FIELD_REQUIRED", "params.value", label + " is required, so it cannot be cleared");
            }
            return null;
        }
        String text = String.valueOf(raw);
        LocalDate born = null;
        if (key.equals("dateOfBirth")) {
            try {
                born = LocalDate.parse(text.trim());
            } catch (DateTimeParseException e) {
                throw rule("INVALID_DATE", "params.value", "Enter the date as YYYY-MM-DD");
            }
        }
        Map<String, String> v = new HashMap<>();
        v.put(key, text);
        ContactInput in = new ContactInput(
                "check@example.com",
                v.get("firstName"),
                v.get("lastName"),
                v.get("phone"),
                v.get("company"),
                v.get("jobTitle"),
                v.get("country"),
                v.get("state"),
                v.get("city"),
                born,
                Map.of());
        List<ApiFieldError> errors = new ArrayList<>();
        Contact.Details details = ContactRules.details(in, errors);
        failOn(errors);
        return ContactRules.value(details, key);
    }

    // ---- the changes; each for at most 1,000 contacts, inside the caller's transaction

    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome status(List<UUID> ids, ContactStatus to, String reason, UUID owner) {
        Instant now = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        boolean subscribing = to == ContactStatus.SUBSCRIBED;
        List<UUID> changed = ids(
                "update contact set status = ?, status_changed_at = ?,"
                        + " consent_at = case when ? then ? else consent_at end,"
                        + " updated_at = ?, updated_by = ?, version = version + 1"
                        + " where id = any(?) and deleted_at is null and status in ('SUBSCRIBED', 'UNSUBSCRIBED')"
                        + " and status <> ? and (cast(? as uuid) is null or created_by = cast(? as uuid))"
                        + " returning id",
                to.name(),
                now,
                subscribing,
                now,
                now,
                actor,
                ids,
                to.name(),
                owner,
                owner);
        if (!changed.isEmpty()) {
            ContactStatus from = subscribing ? ContactStatus.UNSUBSCRIBED : ContactStatus.SUBSCRIBED;
            String name = ActorContext.currentName().orElse("Someone");
            String why = reason.trim();
            jdbc.batchUpdate(
                    "insert into contact_status_change (id, contact_id, from_status, to_status, reason, changed_at,"
                            + " changed_by, changed_by_name) values (?, ?, ?, ?, ?, ?, ?, ?)",
                    changed,
                    500,
                    (ps, id) -> {
                        ps.setObject(1, UuidV7.generate());
                        ps.setObject(2, id);
                        ps.setString(3, from.name());
                        ps.setString(4, to.name());
                        ps.setString(5, why);
                        ps.setTimestamp(6, Timestamp.from(now));
                        ps.setObject(7, actor);
                        ps.setString(8, name);
                    });
            activity.recordMany(
                    SubjectType.CONTACT,
                    changed,
                    ContactService.STATUS_CHANGED,
                    Map.of("from", from.name(), "to", to.name(), "reason", why));
        }
        return new Outcome(changed.size(), ids.size() - changed.size());
    }

    /** Puts the contacts' addresses on the suppression list; their status follows. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome suppress(List<UUID> ids, SuppressionReason reason, String note, UUID owner) {
        return suppressions.suppressContacts(ids, reason, SuppressionReason.Source.BULK, note, owner);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome addTags(List<UUID> ids, List<Tag> chosen, UUID owner) {
        Instant now = Instant.now(clock);
        Map<UUID, Set<UUID>> added = pairs(
                "insert into contact_tag (contact_id, tag_id, added_at, added_by)"
                        + " select c.id, t.tag, ?, ? from contact c cross join unnest(?) as t(tag)"
                        + " where c.id = any(?) and c.deleted_at is null"
                        + " and (cast(? as uuid) is null or c.created_by = cast(? as uuid))"
                        + " on conflict (contact_id, tag_id) do nothing returning contact_id, tag_id",
                now,
                ActorContext.currentOrSystem(),
                chosen.stream().map(Tag::getId).toList(),
                ids,
                owner,
                owner);
        recordTags(added, chosen, ContactService.TAGGED);
        return new Outcome(added.size(), ids.size() - added.size());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome removeTags(List<UUID> ids, List<Tag> chosen, UUID owner) {
        Map<UUID, Set<UUID>> removed = pairs(
                "delete from contact_tag ct using contact c where c.id = ct.contact_id"
                        + " and ct.tag_id = any(?) and ct.contact_id = any(?) and c.deleted_at is null"
                        + " and (cast(? as uuid) is null or c.created_by = cast(? as uuid))"
                        + " returning ct.contact_id, ct.tag_id",
                chosen.stream().map(Tag::getId).toList(),
                ids,
                owner,
                owner);
        recordTags(removed, chosen, ContactService.UNTAGGED);
        return new Outcome(removed.size(), ids.size() - removed.size());
    }

    /** Sets one field to {@code value} (from {@link #checkFieldValue}); null clears it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome setField(List<UUID> ids, String key, Object value, UUID owner) {
        Instant now = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        List<UUID> changed;
        String noted;
        if (key.startsWith(ContactImporter.CUSTOM)) {
            String field = key.substring(ContactImporter.CUSTOM.length());
            String valueJson = value == null ? null : toJson(value);
            changed = ids(
                    "update contact set custom = case when cast(? as jsonb) is null then custom - ?"
                            + " else jsonb_set(custom, array[?], cast(? as jsonb)) end,"
                            + " updated_at = ?, updated_by = ?, version = version + 1"
                            + " where id = any(?) and deleted_at is null"
                            + " and (custom -> ?) is distinct from cast(? as jsonb)"
                            + " and (cast(? as uuid) is null or created_by = cast(? as uuid))"
                            + " returning id",
                    valueJson,
                    field,
                    field,
                    valueJson,
                    now,
                    actor,
                    ids,
                    field,
                    valueJson,
                    owner,
                    owner);
            noted = key;
        } else {
            String column = COLUMNS.get(key);
            changed = ids(
                    "update contact set " + column + " = ?, updated_at = ?, updated_by = ?, version = version + 1"
                            + " where id = any(?) and deleted_at is null and " + column + " is distinct from ?"
                            + " and (cast(? as uuid) is null or created_by = cast(? as uuid))"
                            + " returning id",
                    value,
                    now,
                    actor,
                    ids,
                    value,
                    owner,
                    owner);
            noted = key;
        }
        activity.recordMany(SubjectType.CONTACT, changed, ContactService.UPDATED, Map.of("fields", List.of(noted)));
        return new Outcome(changed.size(), ids.size() - changed.size());
    }

    /**
     * Gives the contacts to another person: they become its owner (creator), with their scope. An address is
     * unique per owner, so contacts whose address the new owner already has are left as they are (skipped), as
     * is all but one of several chosen contacts with the same address.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome owner(List<UUID> ids, UUID newOwner, String newOwnerName, UUID owner) {
        Instant now = Instant.now(clock);
        List<UUID> changed = ids(
                "update contact k set created_by = ?, owner_name = ?, updated_at = ?, updated_by = ?,"
                        + " version = version + 1"
                        + " where k.id = any(?) and k.deleted_at is null and k.created_by <> ?"
                        + " and (cast(? as uuid) is null or k.created_by = cast(? as uuid))"
                        + " and not exists (select 1 from contact o where o.deleted_at is null and o.created_by = ?"
                        + " and lower(o.email) = lower(k.email))"
                        + " and k.id = (select min(d.id::text)::uuid from contact d where d.id = any(?)"
                        + " and d.deleted_at is null and lower(d.email) = lower(k.email))"
                        + " returning k.id",
                newOwner,
                newOwnerName,
                now,
                ActorContext.currentOrSystem(),
                ids,
                newOwner,
                owner,
                owner,
                newOwner,
                ids);
        activity.recordMany(SubjectType.CONTACT, changed, OWNER_CHANGED, Map.of("to", newOwnerName));
        return new Outcome(changed.size(), ids.size() - changed.size());
    }

    /** Soft delete: restorable like a single deleted contact. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome delete(List<UUID> ids, UUID owner) {
        Instant now = Instant.now(clock);
        List<UUID> changed = ids(
                "update contact set deleted_at = ?, updated_at = ?, updated_by = ?, version = version + 1"
                        + " where id = any(?) and deleted_at is null"
                        + " and (cast(? as uuid) is null or created_by = cast(? as uuid))"
                        + " returning id",
                now,
                now,
                ActorContext.currentOrSystem(),
                ids,
                owner,
                owner);
        activity.recordMany(SubjectType.CONTACT, changed, ContactService.DELETED, Map.of());
        return new Outcome(changed.size(), ids.size() - changed.size());
    }

    // ---- helpers

    /** Timeline entries: contacts that got (or lost) the same tags share one batch. */
    private void recordTags(Map<UUID, Set<UUID>> byContact, List<Tag> chosen, String type) {
        Map<UUID, String> names = chosen.stream().collect(Collectors.toMap(Tag::getId, Tag::getName));
        Map<Set<UUID>, List<UUID>> bySet = new LinkedHashMap<>();
        byContact.forEach((contact, tagIds) ->
                bySet.computeIfAbsent(tagIds, k -> new ArrayList<>()).add(contact));
        bySet.forEach((tagIds, contacts) -> activity.recordMany(
                SubjectType.CONTACT,
                contacts,
                type,
                Map.of(
                        "tags",
                        tagIds.stream()
                                .map(names::get)
                                .collect(Collectors.toCollection(() -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER)))
                                .stream()
                                .toList())));
    }

    private CustomField customField(String key) {
        String k = key.substring(ContactImporter.CUSTOM.length());
        return fields.findByKey(k)
                .orElseThrow(() -> rule("UNKNOWN_FIELD", "params.field", "There is no custom field " + k));
    }

    private List<UUID> ids(String sql, Object... args) {
        return jdbc.query(sql, ps -> bind(ps, args), (rs, n) -> rs.getObject(1, UUID.class));
    }

    private Map<UUID, Set<UUID>> pairs(String sql, Object... args) {
        Map<UUID, Set<UUID>> out = new LinkedHashMap<>();
        jdbc.query(sql, ps -> bind(ps, args), rs -> {
            out.computeIfAbsent(rs.getObject(1, UUID.class), k -> new LinkedHashSet<>())
                    .add(rs.getObject(2, UUID.class));
        });
        return out;
    }

    /** Lists of ids become uuid arrays; times become timestamps. */
    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof Collection<?> c) {
                Array array = ps.getConnection().createArrayOf("uuid", c.toArray());
                ps.setArray(i + 1, array);
            } else if (a instanceof Instant t) {
                ps.setTimestamp(i + 1, Timestamp.from(t));
            } else if (a instanceof LocalDate d) {
                ps.setObject(i + 1, d);
            } else if (a == null) {
                ps.setNull(i + 1, java.sql.Types.NULL);
            } else {
                ps.setObject(i + 1, a);
            }
        }
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void failOn(List<ApiFieldError> errors) {
        if (!errors.isEmpty()) {
            ApiFieldError first = errors.getFirst();
            throw new BusinessRuleException(
                    first.code(),
                    first.message(),
                    List.of(new ApiFieldError("params.value", first.code(), first.message())));
        }
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
