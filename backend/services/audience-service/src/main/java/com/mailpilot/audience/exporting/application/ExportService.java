package com.mailpilot.audience.exporting.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.contact.application.ContactExporter;
import com.mailpilot.audience.contact.application.ContactExporter.Criteria;
import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.exporting.application.ExportViews.ColumnOption;
import com.mailpilot.audience.exporting.application.ExportViews.ExportInput;
import com.mailpilot.audience.exporting.application.ExportViews.ExportView;
import com.mailpilot.audience.exporting.domain.ContactExport;
import com.mailpilot.audience.exporting.domain.ContactExport.Format;
import com.mailpilot.audience.exporting.domain.ContactExportRepository;
import com.mailpilot.audience.exporting.domain.ExportStatus;
import com.mailpilot.audience.group.domain.ContactGroupRepository;
import com.mailpilot.audience.list.domain.ContactListRepository;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Contact exports: what to export is checked and recorded here; {@link ExportRunner} writes the file
 * (at once for up to 1,000 contacts, else in the background). Also the history of exports, the
 * download (each one in the audit log), and removing files after 7 days.
 */
@Service
public class ExportService {

    static final String EXPORT = "audience.contact.export";
    static final String CONTACT_VIEW = "audience.contact.view";

    /** Exports this small are written while the exporter waits. */
    public static final int AT_ONCE = 1000;

    /** The most data rows an Excel sheet holds. */
    static final int EXCEL_ROWS = 1_048_575;

    /** How long export files are kept. */
    public static final Duration KEPT_FOR = Duration.ofDays(7);

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm");

    private final ContactExportRepository exports;
    private final ContactExporter exporter;
    private final ContactListRepository lists;
    private final ContactGroupRepository groups;
    private final FileStorage storage;
    private final AuditEventPublisher audit;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ExportService(
            ContactExportRepository exports,
            ContactExporter exporter,
            ContactListRepository lists,
            ContactGroupRepository groups,
            FileStorage storage,
            AuditEventPublisher audit,
            ObjectMapper json,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.tx = new TransactionTemplate(transactions);
        this.exports = exports;
        this.exporter = exporter;
        this.lists = lists;
        this.groups = groups;
        this.storage = storage;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    /** The columns the exporter can choose. */
    @Transactional(readOnly = true)
    public List<ColumnOption> columns() {
        return exporter.columns().entrySet().stream()
                .map(e -> new ColumnOption(e.getKey(), e.getValue()))
                .toList();
    }

    /**
     * Records an export of the contacts the list's {@code query} and {@code custom} conditions find (or
     * of the chosen contacts). Small ones are marked to be written at once.
     */
    @Transactional
    public ExportView create(ExportInput in, PageQuery query, List<CustomFilter> custom) {
        MailPilotPrincipal me = me();
        if (!me.hasPermission(CONTACT_VIEW)) {
            throw new PermissionDeniedException("Exporting contacts needs permission to see them");
        }
        Format format = format(in.format());
        List<String> columns = in.columns() == null ? List.of() : List.copyOf(in.columns());
        exporter.headers(columns);
        List<UUID> chosen = in.contactIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(in.contactIds()));
        if (chosen.size() > ContactExporter.MAX_CHOSEN) {
            throw rule("TOO_MANY_CHOSEN", "contactIds", "Choose at most 1,000 contacts, or export by filter");
        }
        UUID owner = me.ownRecordsOnly(CONTACT_VIEW) || me.ownRecordsOnly(EXPORT) ? me.userId() : null;
        Criteria criteria = new Criteria(
                chosen.isEmpty() ? query.filters() : List.of(),
                chosen.isEmpty() ? query.q() : null,
                chosen.isEmpty() ? custom : List.of(),
                chosen,
                owner);
        long count = exporter.count(criteria);
        if (count == 0) {
            throw rule("NOTHING_TO_EXPORT", "contacts", "No contacts match; there is nothing to export");
        }
        if (format == Format.XLSX && count > EXCEL_ROWS) {
            throw rule(
                    "TOO_MANY_FOR_EXCEL",
                    "format",
                    "An Excel sheet holds at most 1,048,575 contacts. Choose CSV, or narrow the filters");
        }
        Instant now = Instant.now(clock);
        String extension = format == Format.CSV ? ".csv" : ".xlsx";
        @SuppressWarnings("unchecked")
        Map<String, Object> stored = json.convertValue(criteria, Map.class);
        ContactExport e = exports.saveAndFlush(ContactExport.queued(
                "contacts-" + STAMP.format(now.atZone(ZoneOffset.UTC)) + extension,
                format,
                columns,
                stored,
                describe(criteria, count),
                (int) count,
                count > AT_ONCE,
                me.userId(),
                displayName(me),
                me.email(),
                now));
        return view(e);
    }

    @Transactional(readOnly = true)
    public Page<ExportView> history(int page, int size) {
        return exports.history(ownerFilter().orElse(null), PageRequest.of(page, size))
                .map(this::view);
    }

    @Transactional(readOnly = true)
    public ExportView get(UUID id) {
        return view(find(id));
    }

    /** A file to send: its name and content; the download is written to the audit log. */
    public record Download(String fileName, String contentType, long size, InputStream content) {}

    @Transactional
    public Download download(UUID id) {
        ContactExport e = find(id);
        if (e.getStatus() == ExportStatus.EXPIRED) {
            throw new ConflictException("EXPORT_EXPIRED", "This export was removed after 7 days. Export again");
        }
        if (e.getStatus() != ExportStatus.DONE || e.getFileKey() == null) {
            throw new ConflictException("EXPORT_NOT_READY", "This export is not ready yet");
        }
        InputStream content = storage.open(e.getFileKey())
                .orElseThrow(() -> new ConflictException(
                        "EXPORT_EXPIRED", "The file of this export is no longer there. Export again"));
        MailPilotPrincipal me = me();
        audit.publish(new AuditEvent(
                UuidV7.generate(),
                AuditAction.VIEW,
                "ContactExport",
                id.toString(),
                me.userId(),
                TraceIds.current(),
                Instant.now(clock),
                Map.of("file", new FieldChange(null, e.getFileName())),
                displayName(me)));
        return new Download(
                e.getFileName(),
                e.getFormat() == Format.CSV
                        ? "text/csv;charset=UTF-8"
                        : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                e.getFileSize() == null ? -1 : e.getFileSize(),
                content);
    }

    /**
     * Removes files kept 7 days. Each file is deleted from the file store without holding a database
     * connection, then its export marked expired in a short transaction of its own. @return how many
     */
    public int removeExpired() {
        List<ContactExport> old = exports.expired(Instant.now(clock));
        for (ContactExport e : old) {
            storage.delete(e.getFileKey());
            tx.executeWithoutResult(s -> exports.expire(e.getId()));
        }
        return old.size();
    }

    // ---- helpers

    /** "All contacts", "List: Leads, filtered", "12 chosen contacts": what a selection of contacts is. */
    public String describe(Criteria c, long count) {
        if (!c.contactIds().isEmpty()) {
            return count == 1 ? "1 chosen contact" : count + " chosen contacts";
        }
        List<String> parts = new ArrayList<>();
        for (FilterCriterion f : c.filters()) {
            if (f.field().equals("listId") && f.values().size() == 1) {
                name(() -> lists.findById(UUID.fromString(f.value())).map(l -> "List: " + l.getName()))
                        .ifPresent(parts::add);
            } else if (f.field().equals("groupId") && f.values().size() == 1) {
                name(() -> groups.findById(UUID.fromString(f.value())).map(g -> "Group: " + g.getName()))
                        .ifPresent(parts::add);
            }
        }
        boolean otherFilters = c.filters().stream()
                        .anyMatch(f -> !f.field().equals("listId") && !f.field().equals("groupId"))
                || !c.custom().isEmpty()
                || (c.q() != null && !c.q().isBlank());
        if (parts.isEmpty()) {
            parts.add(otherFilters ? "Filtered contacts" : "All contacts");
        } else if (otherFilters) {
            parts.add("filtered");
        }
        return String.join(", ", parts);
    }

    private static Optional<String> name(java.util.function.Supplier<Optional<String>> lookup) {
        try {
            return lookup.get();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    ExportView view(ContactExport e) {
        return new ExportView(
                e.getId(),
                e.getFileName(),
                e.getFormat().name(),
                e.getDescription(),
                e.getColumns(),
                e.getStatus().name(),
                e.getTotalRows(),
                e.getWrittenRows(),
                e.getFileSize(),
                e.getMessage(),
                e.getStatus() == ExportStatus.DONE && e.getFileKey() != null,
                e.getCreatedBy(),
                e.getOwnerName(),
                e.getCreatedAt(),
                e.getFinishedAt(),
                e.getExpiresAt());
    }

    private ContactExport find(UUID id) {
        ContactExport e = exports.findById(id).orElseThrow(() -> NotFoundException.of("Export"));
        ownerFilter().ifPresent(me -> {
            if (!me.equals(e.getCreatedBy())) {
                throw NotFoundException.of("Export");
            }
        });
        return e;
    }

    private static Optional<UUID> ownerFilter() {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(EXPORT))
                .map(MailPilotPrincipal::userId);
    }

    private static MailPilotPrincipal me() {
        return MailPilotSecurity.currentUser()
                .orElseThrow(() -> new PermissionDeniedException("Sign in to export contacts"));
    }

    public static String displayName(MailPilotPrincipal me) {
        if (me.name() != null && !me.name().isBlank()) {
            return me.name().length() > 200 ? me.name().substring(0, 200) : me.name();
        }
        return me.email() != null && !me.email().isBlank() ? me.email() : "Someone";
    }

    private static Format format(String raw) {
        String f = raw == null ? "CSV" : raw.trim().toUpperCase(Locale.ROOT);
        try {
            return Format.valueOf(f);
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_FORMAT", "format", "Choose CSV or Excel");
        }
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
