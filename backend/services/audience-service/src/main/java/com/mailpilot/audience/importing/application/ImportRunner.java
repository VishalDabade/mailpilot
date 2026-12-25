package com.mailpilot.audience.importing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.contact.application.AudienceProperties;
import com.mailpilot.audience.contact.application.ContactImporter;
import com.mailpilot.audience.contact.application.ContactImporter.BatchResult;
import com.mailpilot.audience.contact.application.ContactImporter.ImportRow;
import com.mailpilot.audience.contact.application.ContactImporter.Plan;
import com.mailpilot.audience.contact.application.ContactImporter.RowError;
import com.mailpilot.audience.importing.application.FileRows.FileRow;
import com.mailpilot.audience.importing.application.FileRows.UnreadableFile;
import com.mailpilot.audience.importing.domain.ContactImport;
import com.mailpilot.audience.importing.domain.ContactImportRepository;
import com.mailpilot.audience.importing.domain.ImportStatus;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.AuditPause;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.web.id.UuidV7;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs queued imports, one at a time per worker: counts the rows, then imports them 1,000 per database
 * transaction, saving the progress with each batch, so an import stopped by a restart carries on from
 * its last batch. Per-contact audit events are paused while it runs; one audit event for the whole
 * import is written at the end, and the importer gets a notification.
 */
@Service
public class ImportRunner {

    private static final Logger log = LoggerFactory.getLogger(ImportRunner.class);

    /** Rows per transaction. */
    static final int BATCH = 1000;

    /** Rejected rows kept for the report; the count goes on beyond it. */
    static final int MAX_REPORTED_ERRORS = 10_000;

    public static final String FINISHED = "audience.import_finished";
    public static final String FAILED = "audience.import_failed";

    private final ContactImportRepository imports;
    private final ContactImporter importer;
    private final FileStorage storage;
    private final AudienceProperties props;
    private final AuditEventPublisher audit;
    private final Notifier notifier;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ImportRunner(
            ContactImportRepository imports,
            ContactImporter importer,
            FileStorage storage,
            AudienceProperties props,
            AuditEventPublisher audit,
            Notifier notifier,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactions,
            ObjectMapper json,
            Clock clock) {
        this.imports = imports;
        this.importer = importer;
        this.storage = storage;
        this.props = props;
        this.audit = audit;
        this.notifier = notifier;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.json = json;
        this.clock = clock;
    }

    /** After a restart, imports that were running are queued again. */
    public int resumeInterrupted() {
        Integer n = tx.execute(s -> imports.requeueRunning());
        return n == null ? 0 : n;
    }

    /** Runs the oldest waiting import to its end. @return false when none was waiting */
    public boolean runNext() {
        Optional<UUID> next = tx.execute(s -> imports.claimNext(Instant.now(clock)));
        if (next == null || next.isEmpty()) {
            return false;
        }
        run(next.get());
        return true;
    }

    private record Outcome(ImportStatus status, String message) {}

    private void run(UUID id) {
        ContactImport i = imports.findById(id).orElseThrow();
        Outcome outcome;
        try {
            outcome = importRows(i);
        } catch (UnreadableFile e) {
            outcome = new Outcome(ImportStatus.FAILED, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Import {} stopped", id, e);
            outcome = new Outcome(ImportStatus.FAILED, "The import stopped because of an unexpected error");
        }
        finish(id, outcome);
    }

    private Outcome importRows(ContactImport i) {
        if (i.getFileKey() == null || !storage.exists(i.getFileKey())) {
            return new Outcome(ImportStatus.FAILED, "The uploaded file is no longer there. Upload it again");
        }
        Plan plan = json.convertValue(i.getPlan(), Plan.class);
        Map<Integer, String> mapping = new LinkedHashMap<>();
        i.getMapping().forEach((column, target) -> mapping.put(Integer.parseInt(column), target));

        if (i.getTotalRows() == null) {
            int rows = countRows(i);
            if (rows > props.importRows()) {
                return new Outcome(
                        ImportStatus.FAILED,
                        "The file has " + rows + " rows; at most " + props.importRows() + " can be imported at once");
            }
            tx.executeWithoutResult(s -> imports.counted(i.getId(), rows));
        }

        int reported = i.getFailedCount();
        try (InputStream in = storage.open(i.getFileKey()).orElseThrow();
                FileRows rows = FileRows.open(i.getFileType(), in)) {
            FileRow header = firstNonBlank(rows);
            if (header == null) {
                return new Outcome(ImportStatus.DONE, null);
            }
            List<ImportRow> batch = new ArrayList<>(BATCH);
            int last = i.getNextRow();
            FileRow row;
            while ((row = rows.next()) != null) {
                if (row.number() <= i.getNextRow() || row.blank()) {
                    continue;
                }
                batch.add(new ImportRow(row.number(), values(row, mapping)));
                last = row.number();
                if (batch.size() == BATCH) {
                    if (cancelled(i.getId())) {
                        return new Outcome(ImportStatus.CANCELLED, null);
                    }
                    reported = importBatch(i, plan, batch, last, reported);
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) {
                if (cancelled(i.getId())) {
                    return new Outcome(ImportStatus.CANCELLED, null);
                }
                importBatch(i, plan, batch, last, reported);
            }
            return new Outcome(ImportStatus.DONE, null);
        } catch (IOException e) {
            throw new UnreadableFile("The file could not be read", e);
        }
    }

    private boolean cancelled(UUID id) {
        return Boolean.TRUE.equals(tx.execute(s -> imports.cancelRequested(id)));
    }

    /** One transaction: the contacts, their timelines, the list, group and tags, the progress. */
    private int importBatch(ContactImport i, Plan plan, List<ImportRow> batch, int last, int reported) {
        try (ActorContext.Scope ignored = ActorContext.bind(i.getCreatedBy(), i.getOwnerName())) {
            Integer total = tx.execute(s -> AuditPause.during(() -> {
                BatchResult r = importer.importBatch(batch, plan);
                imports.progressed(
                        i.getId(),
                        last,
                        r.created(),
                        r.updated(),
                        r.skipped(),
                        r.errors().size());
                List<RowError> keep = r.errors().stream()
                        .limit(Math.max(0, MAX_REPORTED_ERRORS - reported))
                        .toList();
                jdbc.batchUpdate(
                        "insert into contact_import_error (import_id, row_number, email, message) values (?, ?, ?, ?)"
                                + " on conflict do nothing",
                        keep,
                        500,
                        (ps, e) -> {
                            ps.setObject(1, i.getId());
                            ps.setInt(2, e.row());
                            ps.setString(3, clip(e.email(), 254));
                            ps.setString(4, clip(e.message(), 500));
                        });
                // each kept rejected row's values, so it can be corrected in the app and imported again
                Map<Integer, Map<String, String>> byNumber = new LinkedHashMap<>();
                batch.forEach(b -> byNumber.put(b.number(), b.values()));
                jdbc.batchUpdate(
                        "insert into contact_import_rejected_row (import_id, row_number, row_values)"
                                + " values (?, ?, cast(? as jsonb)) on conflict do nothing",
                        keep,
                        500,
                        (ps, e) -> {
                            ps.setObject(1, i.getId());
                            ps.setInt(2, e.row());
                            ps.setString(3, rowJson(byNumber.getOrDefault(e.row(), Map.of())));
                        });
                return reported + keep.size();
            }));
            return total == null ? reported : total;
        }
    }

    private void finish(UUID id, Outcome outcome) {
        tx.executeWithoutResult(s -> {
            ContactImport i = imports.findById(id).orElseThrow();
            if (i.getFileKey() != null) {
                storage.delete(i.getFileKey());
            }
            Instant now = Instant.now(clock);
            imports.finished(id, outcome.status().name(), outcome.message(), now);
            imports.flush();
            ContactImport done = imports.findById(id).orElseThrow();
            Map<String, FieldChange> changes = new LinkedHashMap<>();
            changes.put("file", new FieldChange(null, done.getFileName()));
            changes.put("status", new FieldChange(null, outcome.status().name()));
            changes.put("created", new FieldChange(null, done.getCreatedCount()));
            changes.put("updated", new FieldChange(null, done.getUpdatedCount()));
            changes.put("skipped", new FieldChange(null, done.getSkippedCount()));
            changes.put("rejected", new FieldChange(null, done.getFailedCount()));
            audit.publish(new AuditEvent(
                    UuidV7.generate(),
                    AuditAction.CREATE,
                    "ContactImport",
                    id.toString(),
                    done.getCreatedBy(),
                    null,
                    now,
                    changes,
                    done.getOwnerName()));
            Map<String, String> params = new LinkedHashMap<>();
            params.put("file", done.getFileName());
            params.put("created", String.valueOf(done.getCreatedCount()));
            params.put("updated", String.valueOf(done.getUpdatedCount()));
            params.put("skipped", String.valueOf(done.getSkippedCount()));
            params.put("rejected", String.valueOf(done.getFailedCount()));
            params.put("status", outcome.status().name());
            params.put("outcome", outcome.status() == ImportStatus.CANCELLED ? "was stopped" : "finished");
            if (outcome.message() != null) {
                params.put("reason", outcome.message());
            }
            notifier.notify(
                    outcome.status() == ImportStatus.FAILED ? FAILED : FINISHED,
                    new Recipient(done.getCreatedBy(), done.getOwnerEmail(), done.getOwnerName()),
                    params,
                    "/contacts/imports/" + id);
        });
        log.info("Import {} ended: {}", id, outcome.status());
    }

    private int countRows(ContactImport i) {
        try (InputStream in = storage.open(i.getFileKey()).orElseThrow();
                FileRows rows = FileRows.open(i.getFileType(), in)) {
            if (firstNonBlank(rows) == null) {
                return 0;
            }
            int n = 0;
            FileRow row;
            while ((row = rows.next()) != null) {
                if (!row.blank()) {
                    n++;
                }
            }
            return n;
        } catch (IOException e) {
            throw new UnreadableFile("The file could not be read", e);
        }
    }

    private static FileRow firstNonBlank(FileRows rows) {
        FileRow r = rows.next();
        while (r != null && r.blank()) {
            r = rows.next();
        }
        return r;
    }

    private String rowJson(Map<String, String> values) {
        try {
            return json.writeValueAsString(values);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return "{}";
        }
    }

    private static Map<String, String> values(FileRow row, Map<Integer, String> mapping) {
        Map<String, String> out = new LinkedHashMap<>();
        mapping.forEach((column, target) -> {
            String v = row.cell(column);
            if (v != null && !v.isBlank()) {
                out.put(target, v.trim());
            }
        });
        return out;
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
