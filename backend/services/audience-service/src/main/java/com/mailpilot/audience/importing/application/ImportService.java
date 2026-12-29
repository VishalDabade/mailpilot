package com.mailpilot.audience.importing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.contact.application.ContactImporter;
import com.mailpilot.audience.contact.application.ContactImporter.Plan;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.group.domain.ContactGroup;
import com.mailpilot.audience.group.domain.ContactGroupRepository;
import com.mailpilot.audience.importing.application.FileRows.FileRow;
import com.mailpilot.audience.importing.application.FileRows.UnreadableFile;
import com.mailpilot.audience.importing.application.ImportViews.ImportView;
import com.mailpilot.audience.importing.application.ImportViews.Ref;
import com.mailpilot.audience.importing.application.ImportViews.StartInput;
import com.mailpilot.audience.importing.domain.ContactImport;
import com.mailpilot.audience.importing.domain.ContactImport.FileType;
import com.mailpilot.audience.importing.domain.ContactImportRepository;
import com.mailpilot.audience.importing.domain.ImportStatus;
import com.mailpilot.audience.list.domain.ContactList;
import com.mailpilot.audience.list.domain.ContactListRepository;
import com.mailpilot.audience.tag.domain.TagRepository;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.storage.StoredFile;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Contact imports, up to the point a background worker takes over ({@link ImportRunner}): the file is
 * uploaded and kept in local storage, its columns are shown with a suggested match to contact fields,
 * and the importer starts it with their choices. Also the history of imports, cancelling, and the
 * report of rejected rows.
 */
@Service
public class ImportService {

    static final String IMPORT = "audience.contact.import";
    static final String CONTACT_VIEW = "audience.contact.view";
    static final String CONTACT_UPDATE = "audience.contact.update";
    static final String LIST_UPDATE = "audience.list.update";
    static final String GROUP_UPDATE = "audience.group.update";
    static final String TAG_CREATE = "audience.tag.create";

    /** The largest file accepted. */
    public static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

    static final int MAX_COLUMNS = 200;
    static final int SAMPLE_ROWS = 5;
    static final String STORAGE_AREA = "contact-imports";

    /** Uploads not started within this time are removed with their files. */
    static final Duration UNSTARTED_KEPT_FOR = Duration.ofHours(24);

    private final ContactImportRepository imports;
    private final CustomFieldRepository fields;
    private final ContactListRepository lists;
    private final ContactGroupRepository groups;
    private final TagRepository tags;
    private final FileStorage storage;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private final ContactFormService form;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ImportService(
            ContactImportRepository imports,
            CustomFieldRepository fields,
            ContactListRepository lists,
            ContactGroupRepository groups,
            TagRepository tags,
            FileStorage storage,
            JdbcTemplate jdbc,
            ObjectMapper json,
            Clock clock,
            ContactFormService form,
            PlatformTransactionManager transactions) {
        this.form = form;
        this.tx = new TransactionTemplate(transactions);
        this.imports = imports;
        this.fields = fields;
        this.lists = lists;
        this.groups = groups;
        this.tags = tags;
        this.storage = storage;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    // ---- upload

    /**
     * Keeps the file and reads its header and first rows. Nothing is imported yet. Storing and reading the
     * file (up to 50 MB, in the file store) hold no database connection; only the save is a transaction.
     */
    public ImportView upload(String originalName, long size, InputStream content) {
        String name = originalName == null || originalName.isBlank() ? "contacts.csv" : clip(originalName.trim());
        String lower = name.toLowerCase(Locale.ROOT);
        FileType type;
        if (lower.endsWith(".csv") || lower.endsWith(".txt")) {
            type = FileType.CSV;
        } else if (lower.endsWith(".xlsx")) {
            type = FileType.XLSX;
        } else {
            throw rule("FILE_TYPE_NOT_SUPPORTED", "file", "Choose a .csv or .xlsx file");
        }
        if (size > MAX_FILE_BYTES) {
            throw rule("FILE_TOO_LARGE", "file", "The file is larger than 50 MB. Split it into smaller files");
        }
        if (size == 0) {
            throw rule("FILE_EMPTY", "file", "The file is empty");
        }
        StoredFile stored = storage.store(STORAGE_AREA, type == FileType.CSV ? "import.csv" : "import.xlsx", content);
        List<String> columns = new ArrayList<>();
        List<List<String>> sample = new ArrayList<>();
        try (InputStream in = storage.open(stored.key()).orElseThrow();
                FileRows rows = FileRows.open(type, in)) {
            FileRow header = rows.next();
            while (header != null && header.blank()) {
                header = rows.next();
            }
            if (header == null) {
                throw rule("FILE_EMPTY", "file", "The file has no rows");
            }
            if (header.cells().size() > MAX_COLUMNS) {
                throw rule("TOO_MANY_COLUMNS", "file", "The file has more than " + MAX_COLUMNS + " columns");
            }
            for (int i = 0; i < header.cells().size(); i++) {
                String title = header.cells().get(i).trim();
                columns.add(title.isEmpty() ? "Column " + (i + 1) : clip(title));
            }
            FileRow row;
            while (sample.size() < SAMPLE_ROWS && (row = rows.next()) != null) {
                if (!row.blank()) {
                    List<String> cells = new ArrayList<>();
                    for (int i = 0; i < columns.size(); i++) {
                        String v = row.cell(i);
                        cells.add(v == null ? "" : (v.length() > 200 ? v.substring(0, 200) : v));
                    }
                    sample.add(cells);
                }
            }
        } catch (UnreadableFile e) {
            storage.delete(stored.key());
            throw rule("FILE_UNREADABLE", "file", e.getMessage());
        } catch (BusinessRuleException e) {
            storage.delete(stored.key());
            throw e;
        } catch (IOException e) {
            storage.delete(stored.key());
            throw rule("FILE_UNREADABLE", "file", "The file could not be read");
        }
        return tx.execute(status -> saveUpload(name, stored, type, columns, sample));
    }

    private ImportView saveUpload(
            String name, StoredFile stored, FileType type, List<String> columns, List<List<String>> sample) {
        MailPilotPrincipal me = me();
        ContactImport i = imports.save(ContactImport.uploaded(
                name,
                stored.key(),
                type,
                stored.sizeBytes(),
                columns,
                sample,
                me.userId(),
                displayName(me),
                me.email(),
                Instant.now(clock)));
        return view(i);
    }

    // ---- reading

    @Transactional(readOnly = true)
    public Page<ImportView> history(int page, int size) {
        UUID owner = ownerFilter().orElse(null);
        return imports.history(owner, PageRequest.of(page, size)).map(this::view);
    }

    @Transactional(readOnly = true)
    public ImportView get(UUID id) {
        return view(find(id));
    }

    /** The rejected rows as CSV: row number, address, what was wrong. */
    @Transactional(readOnly = true)
    public String errorReport(UUID id) {
        ContactImport i = find(id);
        StringBuilder out = new StringBuilder("﻿Row,Email,Problem\r\n");
        jdbc.query(
                "select row_number, email, message from contact_import_error where import_id = ? order by row_number",
                rs -> {
                    out.append(rs.getInt(1))
                            .append(',')
                            .append(csv(rs.getString(2)))
                            .append(',')
                            .append(csv(rs.getString(3)))
                            .append("\r\n");
                },
                i.getId());
        return out.toString();
    }

    /** The rejected rows with their values, to correct in the app and import again (at most 1,000). */
    @Transactional(readOnly = true)
    public List<ImportViews.RejectedRow> rejectedRows(UUID id) {
        ContactImport i = find(id);
        return jdbc.query(
                """
                select e.row_number, e.email, e.message, cast(v.row_values as text)
                from contact_import_error e
                left join contact_import_rejected_row v
                       on v.import_id = e.import_id and v.row_number = e.row_number
                where e.import_id = ? order by e.row_number limit 1000
                """,
                (rs, n) -> new ImportViews.RejectedRow(
                        rs.getInt(1), rs.getString(2), rs.getString(3), rowValues(rs.getString(4))),
                i.getId());
    }

    private Map<String, String> rowValues(String raw) {
        if (raw == null) {
            return Map.of();
        }
        try {
            return json.readValue(raw, new com.fasterxml.jackson.core.type.TypeReference<Map<String, String>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return Map.of();
        }
    }

    /** A name for the report file. */
    @Transactional(readOnly = true)
    public String errorReportName(UUID id) {
        String base = find(id).getFileName().replaceAll("\\.[A-Za-z0-9]+$", "");
        return base.replaceAll("[^A-Za-z0-9 ._-]", "_") + " - rejected rows.csv";
    }

    // ---- starting, cancelling, discarding

    /** Checks the choices and queues the import; a worker starts it within seconds. */
    @Transactional
    public ImportView start(UUID id, StartInput in) {
        ContactImport i = find(id);
        if (i.getStatus() != ImportStatus.UPLOADED) {
            throw new ConflictException("IMPORT_STARTED", "This import has already been started");
        }
        MailPilotPrincipal me = me();
        Map<String, String> mapping = checkMapping(i.getColumns(), in.mapping());

        String duplicates =
                in.duplicates() == null ? "SKIP" : in.duplicates().trim().toUpperCase(Locale.ROOT);
        if (!duplicates.equals("SKIP") && !duplicates.equals("UPDATE")) {
            throw rule("INVALID_DUPLICATES", "duplicates", "Choose whether known addresses are skipped or updated");
        }
        boolean update = duplicates.equals("UPDATE");
        if (update && !me.hasPermission(CONTACT_UPDATE)) {
            throw new PermissionDeniedException("Updating known contacts needs permission to edit contacts");
        }
        String status = in.status() == null ? "" : in.status().trim().toUpperCase(Locale.ROOT);
        if (!status.equals(ContactStatus.SUBSCRIBED.name()) && !status.equals(ContactStatus.UNSUBSCRIBED.name())) {
            throw rule("STATUS_NOT_SETTABLE", "status", "New contacts are either subscribed or unsubscribed");
        }
        if (status.equals(ContactStatus.SUBSCRIBED.name()) && !in.consent()) {
            throw rule(
                    "CONSENT_REQUIRED",
                    "consent",
                    "Confirm that everyone in the file agreed to receive email from you");
        }

        ContactList list = null;
        if (in.listId() != null) {
            if (!me.hasPermission(LIST_UPDATE)) {
                throw new PermissionDeniedException("Adding contacts to a list needs permission to edit lists");
            }
            list = lists.findById(in.listId())
                    .filter(l -> !me.ownRecordsOnly(LIST_UPDATE) || me.userId().equals(l.getCreatedBy()))
                    .orElseThrow(() -> NotFoundException.of("List"));
        }
        ContactGroup group = null;
        if (in.groupId() != null) {
            if (!me.hasPermission(GROUP_UPDATE)) {
                throw new PermissionDeniedException("Adding contacts to a group needs permission to edit groups");
            }
            group = groups.findById(in.groupId())
                    .filter(g -> !me.ownRecordsOnly(GROUP_UPDATE) || me.userId().equals(g.getCreatedBy()))
                    .orElseThrow(() -> NotFoundException.of("Group"));
        }
        List<UUID> tagIds = in.tagIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(in.tagIds()));
        if (tagIds.size() > 20) {
            throw rule("TOO_MANY_TAGS", "tagIds", "Choose at most 20 tags");
        }
        if (!tagIds.isEmpty() && tags.findAllById(tagIds).size() != tagIds.size()) {
            throw NotFoundException.of("Tag");
        }

        Instant now = Instant.now(clock);
        Plan plan = new Plan(
                i.getFileName(),
                update,
                update && me.ownRecordsOnly(CONTACT_UPDATE) ? me.userId() : null,
                !me.hasPermission(CONTACT_VIEW) || me.ownRecordsOnly(CONTACT_VIEW) ? me.userId() : null,
                status,
                status.equals(ContactStatus.SUBSCRIBED.name()) ? now : null,
                list == null ? null : list.getId(),
                list == null ? null : list.getName(),
                group == null ? null : group.getId(),
                group == null ? null : group.getName(),
                tagIds,
                mapping.containsValue(ContactImporter.TAGS) && me.hasPermission(TAG_CREATE),
                i.getFileType() == FileType.XLSX);
        @SuppressWarnings("unchecked")
        Map<String, Object> planJson = json.convertValue(plan, Map.class);
        i.queue(
                new ContactImport.Choices(
                        mapping, duplicates, status, plan.consentAt(), plan.listId(), plan.groupId(), tagIds, planJson),
                now);
        return view(imports.saveAndFlush(i));
    }

    /**
     * Stops an import: one still waiting ends at once; a running one stops after the rows it is working
     * on (what was imported stays).
     */
    @Transactional
    public ImportView cancel(UUID id) {
        ContactImport i = find(id);
        Instant now = Instant.now(clock);
        if (imports.cancelQueued(id, now) > 0) {
            if (i.getFileKey() != null) {
                storage.delete(i.getFileKey());
                imports.fileRemoved(id);
            }
        } else if (imports.requestCancel(id) == 0) {
            throw new ConflictException("IMPORT_FINISHED", "This import is not running");
        }
        imports.flush();
        return view(imports.findById(id).orElseThrow());
    }

    /** Throws away an upload that was never started, with its file. */
    @Transactional
    public void discard(UUID id) {
        ContactImport i = find(id);
        if (i.getStatus() != ImportStatus.UPLOADED) {
            throw new ConflictException("IMPORT_STARTED", "Only an import that has not started can be discarded");
        }
        remove(i);
    }

    /** Removes uploads never started within a day. @return how many */
    @Transactional
    public int removeAbandoned() {
        List<ContactImport> old = imports.abandoned(Instant.now(clock).minus(UNSTARTED_KEPT_FOR));
        old.forEach(this::remove);
        return old.size();
    }

    private void remove(ContactImport i) {
        if (i.getFileKey() != null) {
            storage.delete(i.getFileKey());
        }
        imports.delete(i);
    }

    // ---- the mapping

    /** Where each column goes, as names the import understands: the suggestion shown first. */
    static Map<String, String> suggest(List<String> columns, List<CustomField> custom) {
        Map<String, String> byName = new HashMap<>();
        Map.ofEntries(
                        Map.entry("email", List.of("email", "emailaddress", "mail", "e-mail", "emailid")),
                        Map.entry("firstName", List.of("firstname", "first", "givenname", "forename", "fname", "name")),
                        Map.entry("lastName", List.of("lastname", "last", "surname", "familyname", "lname")),
                        Map.entry(
                                "phone",
                                List.of("phone", "phonenumber", "mobile", "mobilenumber", "telephone", "tel", "cell")),
                        Map.entry(
                                "company",
                                List.of("company", "companyname", "organisation", "organization", "employer")),
                        Map.entry("jobTitle", List.of("jobtitle", "title", "designation", "position", "role")),
                        Map.entry("country", List.of("country", "countrycode", "nation")),
                        Map.entry("state", List.of("state", "province", "region", "county")),
                        Map.entry("city", List.of("city", "town")),
                        Map.entry("dateOfBirth", List.of("dateofbirth", "dob", "birthday", "birthdate")),
                        Map.entry(ContactImporter.TAGS, List.of("tags", "tag", "labels")))
                .forEach((target, names) -> names.forEach(n -> byName.put(normal(n), target)));
        for (CustomField f : custom) {
            byName.putIfAbsent(normal(f.getKey()), ContactImporter.CUSTOM + f.getKey());
            byName.putIfAbsent(normal(f.getLabel()), ContactImporter.CUSTOM + f.getKey());
        }
        Map<String, String> out = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        for (int c = 0; c < columns.size(); c++) {
            String target = byName.get(normal(columns.get(c)));
            if (target != null && used.add(target)) {
                out.put(String.valueOf(c), target);
            }
        }
        return out;
    }

    private Map<String, String> checkMapping(List<String> columns, Map<String, String> raw) {
        Set<String> known = new HashSet<>(ContactImporter.STANDARD);
        known.add(ContactImporter.TAGS);
        List<CustomField> custom = fields.findAll();
        custom.forEach(f -> known.add(ContactImporter.CUSTOM + f.getKey()));

        Map<String, String> out = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        if (raw != null) {
            for (Map.Entry<String, String> e : raw.entrySet()) {
                String target = e.getValue() == null ? "" : e.getValue().trim();
                if (target.isEmpty()) {
                    continue;
                }
                int column;
                try {
                    column = Integer.parseInt(e.getKey());
                } catch (NumberFormatException ex) {
                    column = -1;
                }
                if (column < 0 || column >= columns.size()) {
                    throw rule("UNKNOWN_COLUMN", "mapping", "The file has no column " + e.getKey());
                }
                if (!known.contains(target)) {
                    throw rule("UNKNOWN_FIELD", "mapping", "There is no contact field " + target);
                }
                if (!used.add(target)) {
                    throw rule(
                            "FIELD_MAPPED_TWICE",
                            "mapping",
                            "Two columns go to the same field (" + label(target, custom) + "); choose one");
                }
                out.put(String.valueOf(column), target);
            }
        }
        if (!used.contains(ContactImporter.EMAIL)) {
            throw rule("EMAIL_NOT_MAPPED", "mapping", "Choose the column that holds the email addresses");
        }
        List<String> missing = new ArrayList<>();
        form.requiredStandard().stream()
                .filter(k -> !used.contains(k))
                .forEach(k -> missing.add(ContactFormService.LABELS.get(k)));
        custom.stream()
                .filter(CustomField::isRequired)
                .filter(f -> !used.contains(ContactImporter.CUSTOM + f.getKey()))
                .forEach(f -> missing.add(f.getLabel()));
        if (!missing.isEmpty()) {
            throw rule(
                    "REQUIRED_FIELD_NOT_MAPPED",
                    "mapping",
                    "Every contact needs " + String.join(", ", missing) + ": choose the column that holds it");
        }
        return out;
    }

    private static String label(String target, List<CustomField> custom) {
        if (target.startsWith(ContactImporter.CUSTOM)) {
            String key = target.substring(ContactImporter.CUSTOM.length());
            return custom.stream()
                    .filter(f -> f.getKey().equals(key))
                    .map(CustomField::getLabel)
                    .findFirst()
                    .orElse(key);
        }
        return ContactFormService.LABELS.getOrDefault(target, target);
    }

    private static String normal(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    // ---- views and access

    ImportView view(ContactImport i) {
        Map<String, String> mapping =
                i.getStatus() == ImportStatus.UPLOADED ? suggest(i.getColumns(), fields.findAll()) : i.getMapping();
        Map<String, Object> plan = i.getPlan() == null ? Map.of() : i.getPlan();
        return new ImportView(
                i.getId(),
                i.getFileName(),
                i.getFileType().name(),
                i.getFileSize(),
                i.getStatus().name(),
                i.getColumns(),
                i.getSample(),
                mapping,
                i.getDuplicates(),
                i.getContactStatus(),
                i.getListId() == null ? null : new Ref(i.getListId(), (String) plan.get("listName")),
                i.getGroupId() == null ? null : new Ref(i.getGroupId(), (String) plan.get("groupName")),
                i.getTagIds(),
                i.getTotalRows(),
                i.getCreatedCount() + i.getUpdatedCount() + i.getSkippedCount() + i.getFailedCount(),
                i.getCreatedCount(),
                i.getUpdatedCount(),
                i.getSkippedCount(),
                i.getFailedCount(),
                i.isCancelRequested(),
                i.getMessage(),
                i.getCreatedBy(),
                i.getOwnerName(),
                i.getCreatedAt(),
                i.getStartedAt(),
                i.getFinishedAt());
    }

    private ContactImport find(UUID id) {
        ContactImport i = imports.findById(id).orElseThrow(() -> NotFoundException.of("Import"));
        ownerFilter().ifPresent(me -> {
            if (!me.equals(i.getCreatedBy())) {
                throw NotFoundException.of("Import");
            }
        });
        return i;
    }

    /** Importers with the permission for their own records see only their own imports. */
    private static Optional<UUID> ownerFilter() {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(IMPORT))
                .map(MailPilotPrincipal::userId);
    }

    private static MailPilotPrincipal me() {
        return MailPilotSecurity.currentUser()
                .orElseThrow(() -> new PermissionDeniedException("Sign in to import contacts"));
    }

    private static String displayName(MailPilotPrincipal me) {
        if (me.name() != null && !me.name().isBlank()) {
            return clip(me.name());
        }
        return me.email() != null && !me.email().isBlank() ? clip(me.email()) : "Someone";
    }

    private static String clip(String s) {
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static String csv(String v) {
        if (v == null) {
            return "";
        }
        String safe = v;
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) {
            safe = "'" + safe; // a spreadsheet must not run it as a formula
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
