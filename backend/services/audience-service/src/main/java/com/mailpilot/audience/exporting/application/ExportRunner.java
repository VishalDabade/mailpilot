package com.mailpilot.audience.exporting.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.contact.application.ContactExporter;
import com.mailpilot.audience.contact.application.ContactExporter.Chunk;
import com.mailpilot.audience.contact.application.ContactExporter.Criteria;
import com.mailpilot.audience.exporting.domain.ContactExport;
import com.mailpilot.audience.exporting.domain.ContactExport.Format;
import com.mailpilot.audience.exporting.domain.ContactExportRepository;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.storage.StoredFile;
import com.mailpilot.common.web.id.UuidV7;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes export files: reads the contacts 1,000 at a time, writes them to a temporary file (CSV or
 * Excel, streamed, so memory stays flat), then keeps the file in local storage for 7 days. Each export
 * is written to the audit log; background exports also notify their owner.
 */
@Service
public class ExportRunner {

    private static final Logger log = LoggerFactory.getLogger(ExportRunner.class);

    static final int PAGE = 1000;
    static final String STORAGE_AREA = "contact-exports";

    public static final String READY = "audience.export_ready";
    public static final String FAILED = "audience.export_failed";

    private final ContactExportRepository exports;
    private final ContactExporter exporter;
    private final FileStorage storage;
    private final AuditEventPublisher audit;
    private final Notifier notifier;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ExportRunner(
            ContactExportRepository exports,
            ContactExporter exporter,
            FileStorage storage,
            AuditEventPublisher audit,
            Notifier notifier,
            PlatformTransactionManager transactions,
            ObjectMapper json,
            Clock clock) {
        this.exports = exports;
        this.exporter = exporter;
        this.storage = storage;
        this.audit = audit;
        this.notifier = notifier;
        this.tx = new TransactionTemplate(transactions);
        this.json = json;
        this.clock = clock;
    }

    /** After a restart, exports that were running start again. */
    public int resumeInterrupted() {
        Integer n = tx.execute(s -> exports.requeueRunning());
        return n == null ? 0 : n;
    }

    /** Writes the oldest waiting export. @return false when none was waiting */
    public boolean runNext() {
        Optional<UUID> next = tx.execute(s -> exports.claimNext(Instant.now(clock)));
        if (next == null || next.isEmpty()) {
            return false;
        }
        run(next.get());
        return true;
    }

    /** Writes this export now, while the exporter waits, unless a worker already took it. */
    public void runNow(UUID id) {
        Optional<UUID> claimed = tx.execute(s -> exports.claim(id, Instant.now(clock)));
        if (claimed != null && claimed.isPresent()) {
            run(id);
        }
    }

    private void run(UUID id) {
        ContactExport e = exports.findById(id).orElseThrow();
        Path temp = null;
        try {
            temp = Files.createTempFile("mailpilot-export-", e.getFormat() == Format.CSV ? ".csv" : ".xlsx");
            int rows = write(e, temp);
            StoredFile stored;
            try (InputStream in = Files.newInputStream(temp)) {
                stored = storage.store(STORAGE_AREA, e.getFileName(), in);
            }
            finish(e, rows, stored, null);
        } catch (IOException | UncheckedIOException ex) {
            log.error("Export {} could not be written", id, ex);
            finish(e, 0, null, "The file could not be written");
        } catch (RuntimeException ex) {
            log.error("Export {} stopped", id, ex);
            finish(e, 0, null, "The export stopped because of an unexpected error");
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // the temporary folder is cleaned by the system
                }
            }
        }
    }

    private int write(ContactExport e, Path temp) throws IOException {
        Criteria criteria = json.convertValue(e.getCriteria(), Criteria.class);
        List<String> columns = e.getColumns();
        List<String> headers = exporter.headers(columns);
        try (OutputStream out = Files.newOutputStream(temp)) {
            return e.getFormat() == Format.CSV
                    ? writeCsv(e.getId(), out, criteria, columns, headers)
                    : writeExcel(e.getId(), out, criteria, columns, headers);
        }
    }

    private int writeCsv(UUID id, OutputStream raw, Criteria criteria, List<String> columns, List<String> headers)
            throws IOException {
        Writer out = new BufferedWriter(new OutputStreamWriter(raw, StandardCharsets.UTF_8), 65_536);
        out.write('﻿'); // Excel then reads the file as UTF-8
        line(out, headers);
        int written = 0;
        UUID after = null;
        do {
            Chunk chunk = exporter.page(criteria, columns, after, PAGE);
            for (List<String> row : chunk.rows()) {
                line(out, row);
            }
            written += chunk.rows().size();
            after = chunk.last();
            progress(id, written);
        } while (after != null);
        out.flush();
        return written;
    }

    private int writeExcel(UUID id, OutputStream out, Criteria criteria, List<String> columns, List<String> headers)
            throws IOException {
        Workbook book = new Workbook(out, "MailPilot", "1.0");
        Worksheet sheet = book.newWorksheet("Contacts");
        for (int c = 0; c < headers.size(); c++) {
            sheet.inlineString(0, c, headers.get(c));
            sheet.style(0, c).bold().set();
        }
        sheet.freezePane(0, 1);
        int written = 0;
        UUID after = null;
        do {
            Chunk chunk = exporter.page(criteria, columns, after, PAGE);
            for (List<String> row : chunk.rows()) {
                written++;
                for (int c = 0; c < row.size(); c++) {
                    String v = row.get(c);
                    if (v != null && !v.isEmpty()) {
                        sheet.inlineString(written, c, v); // text, never a formula
                    }
                }
            }
            sheet.flush();
            after = chunk.last();
            progress(id, written);
        } while (after != null);
        sheet.finish();
        book.finish();
        return written;
    }

    private void progress(UUID id, int written) {
        tx.executeWithoutResult(s -> exports.progressed(id, written));
    }

    private void finish(ContactExport e, int rows, StoredFile stored, String failure) {
        Instant now = Instant.now(clock);
        tx.executeWithoutResult(s -> {
            if (failure == null) {
                exports.done(e.getId(), rows, stored.key(), stored.sizeBytes(), now, now.plus(ExportService.KEPT_FOR));
            } else {
                exports.failed(e.getId(), failure, now);
            }
            Map<String, FieldChange> changes = new LinkedHashMap<>();
            changes.put("contacts", new FieldChange(null, e.getDescription()));
            changes.put("format", new FieldChange(null, e.getFormat().name()));
            changes.put("columns", new FieldChange(null, String.join(", ", e.getColumns())));
            changes.put("rows", new FieldChange(null, rows));
            changes.put("status", new FieldChange(null, failure == null ? "DONE" : "FAILED"));
            audit.publish(new AuditEvent(
                    UuidV7.generate(),
                    AuditAction.EXPORT,
                    "ContactExport",
                    e.getId().toString(),
                    e.getCreatedBy(),
                    null,
                    now,
                    changes,
                    e.getOwnerName()));
            if (e.isNotify()) {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("file", e.getFileName());
                params.put("contacts", e.getDescription());
                params.put("rows", String.valueOf(rows));
                if (failure != null) {
                    params.put("reason", failure);
                }
                notifier.notify(
                        failure == null ? READY : FAILED,
                        new Recipient(e.getCreatedBy(), e.getOwnerEmail(), e.getOwnerName()),
                        params,
                        "/contacts/imports?export=" + e.getId());
            }
        });
        log.info("Export {} ended: {} ({} rows)", e.getId(), failure == null ? "DONE" : "FAILED", rows);
    }

    // ---- CSV

    private static void line(Writer out, List<String> values) throws IOException {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.write(',');
            }
            out.write(cell(values.get(i)));
        }
        out.write("\r\n");
    }

    /** Quoted when needed; a value a spreadsheet would run as a formula gets a leading apostrophe. */
    static String cell(String v) {
        if (v == null || v.isEmpty()) {
            return "";
        }
        String safe = "=+-@\t\r".indexOf(v.charAt(0)) >= 0 ? "'" + v : v;
        if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }
}
