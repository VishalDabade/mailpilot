package com.mailpilot.audience.contact.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.activity.application.ActivityLog;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.contact.application.ContactViews.ContactInput;
import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.audience.contact.domain.ContactRepository;
import com.mailpilot.audience.contact.domain.ContactSource;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.audience.field.application.CustomValues;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.group.domain.GroupMemberRepository;
import com.mailpilot.audience.list.domain.ListMemberRepository;
import com.mailpilot.audience.list.domain.MemberSource;
import com.mailpilot.audience.tag.domain.Tag;
import com.mailpilot.audience.tag.domain.TagRepository;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.id.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a batch of imported rows into contacts, with the same rules as contacts added by hand. New
 * addresses become contacts; known ones are left as they are or have the file's non-empty values filled
 * in, as the importer chose. A contact's status is never changed by an import. Every contact in the file
 * (new or known) goes on the chosen list and group and gets the chosen tags.
 *
 * <p>Runs in the caller's transaction, one batch at a time; status history, tags and timeline entries are
 * written with batched inserts.
 */
@Service
public class ContactImporter {

    /** Where a file column goes. */
    public static final String EMAIL = "email";

    public static final String TAGS = "tags";
    public static final String CUSTOM = "custom:";
    public static final List<String> STANDARD = List.of(
            EMAIL, "firstName", "lastName", "phone", "company", "jobTitle", "country", "state", "city", "dateOfBirth");

    private static final Pattern NUMBER = Pattern.compile("^\\d+(\\.\\d+)?$");
    private static final LocalDate EXCEL_DAY_ZERO = LocalDate.of(1899, 12, 30);
    private static final Map<String, String> COUNTRY_NAMES = countryNames();

    /**
     * One row of the file, numbered as a spreadsheet shows it (the header is row 1).
     *
     * @param values target ("email", "firstName", "custom:plan", "tags") to the text in the file
     */
    public record ImportRow(int number, Map<String, String> values) {}

    /**
     * What the importer chose, and what they may do (fixed when the import was started).
     *
     * @param update fill in known contacts (else leave them as they are)
     * @param updateOwner when the importer may change only their own contacts: themselves; else null
     * @param reachOwner when the importer sees only their own contacts: themselves; else null. Known
     *     contacts out of reach are skipped without a word
     * @param createTags whether unknown tag names in a tags column become new tags
     * @param excelDates the file is a spreadsheet, so a plain number in a date column is a date
     */
    public record Plan(
            String fileName,
            boolean update,
            UUID updateOwner,
            UUID reachOwner,
            String status,
            Instant consentAt,
            UUID listId,
            String listName,
            UUID groupId,
            String groupName,
            List<UUID> tagIds,
            boolean createTags,
            boolean excelDates) {}

    public record RowError(int row, String email, String message) {}

    /** Rows created, updated, skipped (known and left alone, or repeated in the file) and rejected. */
    public record BatchResult(int created, int updated, int skipped, List<RowError> errors) {}

    private final ContactRepository contacts;
    private final CustomFieldRepository fields;
    private final TagRepository tags;
    private final ListMemberRepository listMembers;
    private final GroupMemberRepository groupMembers;
    private final ActivityLog activity;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final ContactFormService form;
    private final Suppressions suppressions;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ContactImporter(
            ContactRepository contacts,
            CustomFieldRepository fields,
            TagRepository tags,
            ListMemberRepository listMembers,
            GroupMemberRepository groupMembers,
            ActivityLog activity,
            JdbcTemplate jdbc,
            ObjectMapper json,
            Clock clock,
            ContactFormService form,
            Suppressions suppressions) {
        this.form = form;
        this.suppressions = suppressions;
        this.contacts = contacts;
        this.fields = fields;
        this.tags = tags;
        this.listMembers = listMembers;
        this.groupMembers = groupMembers;
        this.activity = activity;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Must run inside a transaction, as the person who started the import. */
    @Transactional(propagation = Propagation.MANDATORY)
    public BatchResult importBatch(List<ImportRow> rows, Plan plan) {
        Instant now = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        String actorName = ActorContext.currentName().orElse("Someone");
        Batch b = new Batch(
                plan,
                fields.findAll(),
                form.requiredStandard(),
                tagIds(rows, plan),
                known(rows, plan.reachOwner()),
                actorName);
        rows.forEach(b::add);

        contacts.saveAll(b.created);
        contacts.flush();
        writeStatusHistory(b.created, plan, now, actor, actorName);
        writeActivity(b.created, b.updated, plan, now, actor, actorName);
        writeTags(b.rowTags, now, actor);
        addToList(b.everyone, plan, now, actor);
        addToGroup(b.everyone, plan, now, actor, actorName);
        suppressions.enforce(b.created.stream().map(Contact::getEmail).toList());
        return new BatchResult(b.created.size(), b.updatedRows, b.skipped, b.errors);
    }

    /** The contacts the batch's addresses already belong to, by lower-case address. */
    private Map<String, Contact> known(List<ImportRow> rows, UUID reachOwner) {
        Set<String> emails = new LinkedHashSet<>();
        rows.forEach(r -> {
            String e = r.values().get(EMAIL);
            if (e != null && !e.isBlank()) {
                emails.add(e.trim().toLowerCase(Locale.ROOT));
            }
        });
        Map<String, Contact> known = new HashMap<>();
        if (!emails.isEmpty()) {
            // OWN importers match only their own contacts (an address is unique per owner); others match any,
            // their own first
            UUID me = ActorContext.currentOrSystem();
            contacts.findAllByEmails(emails, reachOwner)
                    .forEach(c -> known.merge(
                            c.getEmail().toLowerCase(Locale.ROOT), c, (a, b) -> me.equals(b.getCreatedBy()) ? b : a));
        }
        return known;
    }

    /** What one batch does, row by row, before anything is written. */
    private final class Batch {

        private final Plan plan;
        private final List<CustomField> customFields;
        /** Built-in fields a new contact must have; known contacts keep their values when a cell is empty. */
        private final List<String> requiredStandard;

        private final Map<String, UUID> tagIdsByName;
        private final Map<String, Contact> known;
        private final String actorName;

        final List<RowError> errors = new ArrayList<>();
        final List<Contact> created = new ArrayList<>();
        final Map<UUID, List<String>> updated = new LinkedHashMap<>();
        final Set<UUID> everyone = new LinkedHashSet<>();
        final Map<UUID, Set<UUID>> rowTags = new LinkedHashMap<>();
        int skipped;
        int updatedRows;

        Batch(
                Plan plan,
                List<CustomField> customFields,
                List<String> requiredStandard,
                Map<String, UUID> tagIdsByName,
                Map<String, Contact> known,
                String actorName) {
            this.plan = plan;
            this.customFields = customFields;
            this.requiredStandard = requiredStandard;
            this.tagIdsByName = tagIdsByName;
            this.known = known;
            this.actorName = actorName;
        }

        void add(ImportRow row) {
            Map<String, String> v = row.values();
            String rawEmail = clean(v.get(EMAIL));
            List<ApiFieldError> problems = new ArrayList<>();
            LocalDate born = date(v.get("dateOfBirth"), plan.excelDates(), problems);
            Contact existing = rawEmail == null ? null : known.get(rawEmail.toLowerCase(Locale.ROOT));
            Contact contact =
                    existing == null ? create(v, rawEmail, born, problems) : known(existing, v, born, problems);
            if (!problems.isEmpty()) {
                errors.add(
                        new RowError(row.number(), rawEmail, problems.getFirst().message()));
                return;
            }
            if (contact != null) {
                tag(contact, v);
            }
        }

        private Contact create(Map<String, String> v, String rawEmail, LocalDate born, List<ApiFieldError> problems) {
            ContactInput in = new ContactInput(
                    rawEmail,
                    v.get("firstName"),
                    v.get("lastName"),
                    v.get("phone"),
                    v.get("company"),
                    v.get("jobTitle"),
                    country(v.get("country")),
                    v.get("state"),
                    v.get("city"),
                    born,
                    customValues(v));
            Contact.Details details = ContactRules.details(in, problems);
            ContactRules.required(details, requiredStandard, problems);
            Map<String, Object> custom = CustomValues.check(customFields, in.custom(), problems);
            if (!problems.isEmpty()) {
                return null;
            }
            ContactStatus status = ContactStatus.valueOf(plan.status());
            Contact contact = Contact.create(
                    details,
                    status,
                    ContactSource.IMPORT,
                    status == ContactStatus.SUBSCRIBED ? plan.consentAt() : null,
                    actorName);
            contact.replaceCustom(custom);
            created.add(contact);
            known.put(details.email().toLowerCase(Locale.ROOT), contact);
            return contact;
        }

        /** @return the contact, or null when it is out of the importer's reach */
        private Contact known(Contact existing, Map<String, String> v, LocalDate born, List<ApiFieldError> problems) {
            if (plan.reachOwner() != null && !plan.reachOwner().equals(existing.getCreatedBy())) {
                skipped++;
                return null;
            }
            boolean mayUpdate = plan.update()
                    && (plan.updateOwner() == null || plan.updateOwner().equals(existing.getCreatedBy()));
            if (!mayUpdate) {
                skipped++;
                return existing;
            }
            List<String> changed = fillIn(existing, v, born, customFields, problems);
            if (!problems.isEmpty()) {
                return null;
            }
            if (changed.isEmpty() || created.contains(existing)) {
                skipped++;
            } else {
                updatedRows++;
                updated.merge(existing.getId(), changed, (a, b) -> {
                    List<String> all = new ArrayList<>(a);
                    b.stream().filter(f -> !all.contains(f)).forEach(all::add);
                    return all;
                });
            }
            return existing;
        }

        private void tag(Contact contact, Map<String, String> v) {
            everyone.add(contact.getId());
            Set<UUID> wanted = new LinkedHashSet<>(plan.tagIds());
            for (String name : tagNames(v.get(TAGS))) {
                UUID tag = tagIdsByName.get(name.toLowerCase(Locale.ROOT));
                if (tag != null) {
                    wanted.add(tag);
                }
            }
            if (!wanted.isEmpty()) {
                rowTags.computeIfAbsent(contact.getId(), k -> new LinkedHashSet<>())
                        .addAll(wanted);
            }
        }
    }

    // ---- known contacts

    /** Puts the row's non-empty values on a known contact. @return what changed */
    private List<String> fillIn(
            Contact c,
            Map<String, String> v,
            LocalDate born,
            List<CustomField> customFields,
            List<ApiFieldError> errors) {
        ContactInput merged = new ContactInput(
                c.getEmail(),
                or(v.get("firstName"), c.getFirstName()),
                or(v.get("lastName"), c.getLastName()),
                or(v.get("phone"), c.getPhone()),
                or(v.get("company"), c.getCompany()),
                or(v.get("jobTitle"), c.getJobTitle()),
                or(country(v.get("country")), c.getCountry()),
                or(v.get("state"), c.getState()),
                or(v.get("city"), c.getCity()),
                born != null ? born : c.getDateOfBirth(),
                null);
        Contact.Details details = ContactRules.details(merged, errors);
        Map<String, Object> custom = new LinkedHashMap<>(c.getCustom());
        custom.putAll(customValues(v));
        Map<String, Object> checked = CustomValues.check(customFields, custom, errors);
        if (!errors.isEmpty()) {
            return List.of();
        }
        List<String> changed = new ArrayList<>(c.update(details));
        c.replaceCustom(checked).forEach(key -> changed.add("custom:" + key));
        return changed;
    }

    // ---- batched writes

    private void writeStatusHistory(List<Contact> created, Plan plan, Instant now, UUID actor, String actorName) {
        String reason = "Imported from " + limit(plan.fileName(), 480);
        jdbc.batchUpdate(
                "insert into contact_status_change (id, contact_id, from_status, to_status, reason, changed_at,"
                        + " changed_by, changed_by_name) values (?, ?, null, ?, ?, ?, ?, ?)",
                created,
                500,
                (ps, c) -> {
                    ps.setObject(1, UuidV7.generate());
                    ps.setObject(2, c.getId());
                    ps.setString(3, c.getStatus().name());
                    ps.setString(4, reason);
                    ps.setTimestamp(5, Timestamp.from(now));
                    ps.setObject(6, actor);
                    ps.setString(7, actorName);
                });
    }

    private void writeActivity(
            List<Contact> created,
            Map<UUID, List<String>> updated,
            Plan plan,
            Instant now,
            UUID actor,
            String actorName) {
        List<Object[]> entries = new ArrayList<>();
        String createdDetails = toJson(Map.of("source", ContactSource.IMPORT.name(), "file", plan.fileName()));
        created.forEach(c -> entries.add(new Object[] {c.getId(), "CREATED", createdDetails}));
        updated.forEach((id, changed) ->
                entries.add(new Object[] {id, "UPDATED", toJson(Map.of("fields", changed, "file", plan.fileName()))}));
        jdbc.batchUpdate(
                "insert into audience_activity (id, subject_type, subject_id, type, occurred_at, actor_id, actor_name,"
                        + " details) values (?, 'CONTACT', ?, ?, ?, ?, ?, cast(? as jsonb))",
                entries,
                500,
                (ps, e) -> {
                    ps.setObject(1, UuidV7.generate());
                    ps.setObject(2, e[0]);
                    ps.setString(3, (String) e[1]);
                    ps.setTimestamp(4, Timestamp.from(now));
                    ps.setObject(5, actor);
                    ps.setString(6, actorName);
                    ps.setString(7, (String) e[2]);
                });
    }

    private void writeTags(Map<UUID, Set<UUID>> rowTags, Instant now, UUID actor) {
        List<UUID[]> pairs = new ArrayList<>();
        rowTags.forEach((contact, tagSet) -> tagSet.forEach(tag -> pairs.add(new UUID[] {contact, tag})));
        jdbc.batchUpdate(
                "insert into contact_tag (contact_id, tag_id, added_at, added_by) values (?, ?, ?, ?)"
                        + " on conflict (contact_id, tag_id) do nothing",
                pairs,
                500,
                (ps, p) -> {
                    ps.setObject(1, p[0]);
                    ps.setObject(2, p[1]);
                    ps.setTimestamp(3, Timestamp.from(now));
                    ps.setObject(4, actor);
                });
    }

    private void addToList(Set<UUID> ids, Plan plan, Instant now, UUID actor) {
        if (plan.listId() == null || ids.isEmpty()) {
            return;
        }
        Set<UUID> toAdd = new LinkedHashSet<>(ids);
        toAdd.removeAll(listMembers.onList(plan.listId(), ids));
        if (toAdd.isEmpty()) {
            return;
        }
        listMembers.add(plan.listId(), toAdd, null, now, actor, MemberSource.IMPORT.name());
        activity.recordMany(
                SubjectType.CONTACT,
                toAdd,
                "ADDED_TO_LIST",
                Map.of("list", plan.listName(), "listId", plan.listId().toString()));
    }

    private void addToGroup(Set<UUID> ids, Plan plan, Instant now, UUID actor, String actorName) {
        if (plan.groupId() == null || ids.isEmpty()) {
            return;
        }
        groupMembers.add(
                plan.groupId(),
                ids,
                null,
                "IMPORT",
                now,
                actor,
                actorName,
                "ADDED_TO_GROUP",
                toJson(Map.of(
                        "group", plan.groupName(), "groupId", plan.groupId().toString())));
    }

    // ---- values

    /** Tag names in the batch, to their ids; unknown names become tags when the importer may add tags. */
    private Map<String, UUID> tagIds(List<ImportRow> rows, Plan plan) {
        Set<String> names = new LinkedHashSet<>();
        rows.forEach(r -> names.addAll(tagNames(r.values().get(TAGS))));
        if (names.isEmpty()) {
            return Map.of();
        }
        Map<String, UUID> out = new HashMap<>();
        tags.findAll().forEach(t -> out.put(t.getName().toLowerCase(Locale.ROOT), t.getId()));
        if (plan.createTags()) {
            for (String name : names) {
                String key = name.toLowerCase(Locale.ROOT);
                if (!out.containsKey(key)) {
                    Tag t = tags.saveAndFlush(new Tag(name, "default"));
                    out.put(key, t.getId());
                }
            }
        }
        return out;
    }

    static List<String> tagNames(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[,;|]")) {
            String n = part.trim().replaceAll("\\s+", " ");
            if (!n.isEmpty() && n.length() <= 50 && !out.contains(n)) {
                out.add(n);
            }
        }
        return out;
    }

    private static Map<String, Object> customValues(Map<String, String> v) {
        Map<String, Object> out = new LinkedHashMap<>();
        v.forEach((target, value) -> {
            if (target.startsWith(CUSTOM) && value != null && !value.isBlank()) {
                out.put(target.substring(CUSTOM.length()), value.trim());
            }
        });
        return out;
    }

    /** yyyy-MM-dd, or in a spreadsheet the day number Excel stores. */
    private static LocalDate date(String raw, boolean excel, List<ApiFieldError> errors) {
        String v = clean(raw);
        if (v == null) {
            return null;
        }
        try {
            if (excel && NUMBER.matcher(v).matches()) {
                return EXCEL_DAY_ZERO.plusDays((long) Double.parseDouble(v));
            }
            return LocalDate.parse(v.length() > 10 ? v.substring(0, 10) : v);
        } catch (DateTimeParseException | NumberFormatException e) {
            errors.add(new ApiFieldError("dateOfBirth", "INVALID_DATE", "Date of birth must look like 1990-04-01"));
            return null;
        }
    }

    /** An ISO code ("IN") or an English name ("India"). */
    private static String country(String raw) {
        String v = clean(raw);
        if (v == null || v.length() == 2) {
            return v;
        }
        return COUNTRY_NAMES.getOrDefault(v.toLowerCase(Locale.ROOT), v);
    }

    private static Map<String, String> countryNames() {
        Map<String, String> out = new HashMap<>();
        for (String code : Locale.getISOCountries()) {
            out.put(Locale.of("", code).getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT), code);
        }
        return Map.copyOf(out);
    }

    private static String or(String fromFile, String current) {
        String v = clean(fromFile);
        return v != null ? v : current;
    }

    private static String clean(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        return v.isEmpty() ? null : v;
    }

    private static String limit(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private String toJson(Map<String, Object> value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
