package com.mailpilot.audience.suppression.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.contact.application.Suppressions;
import com.mailpilot.audience.contact.application.Suppressions.AddOutcome;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.contact.domain.SuppressionReason.Source;
import com.mailpilot.audience.importing.application.FileRows;
import com.mailpilot.audience.importing.application.FileRows.FileRow;
import com.mailpilot.audience.importing.application.FileRows.UnreadableFile;
import com.mailpilot.audience.importing.domain.ContactImport.FileType;
import com.mailpilot.audience.suppression.application.SuppressionImports.Layout;
import com.mailpilot.audience.suppression.application.SuppressionViews.InvalidRow;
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
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads a suppression import, 1,000 addresses per transaction, as the person who uploaded it. Adding is
 * idempotent, so an import cut off by a restart is simply read again from the start.
 */
@Service
public class SuppressionImportRunner {

    public static final String FINISHED = "audience.suppression_import_finished";
    public static final String FAILED = "audience.suppression_import_failed";

    /** Files up to this size are read while the uploader waits. */
    public static final long AT_ONCE_BYTES = 256L * 1024;

    static final int BATCH = 1000;
    static final int SAMPLE = 20;

    private static final Logger log = LoggerFactory.getLogger(SuppressionImportRunner.class);

    private final JdbcTemplate jdbc;
    private final Suppressions suppressions;
    private final FileStorage storage;
    private final AuditEventPublisher audit;
    private final Notifier notifier;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public SuppressionImportRunner(
            JdbcTemplate jdbc,
            Suppressions suppressions,
            FileStorage storage,
            AuditEventPublisher audit,
            Notifier notifier,
            PlatformTransactionManager transactions,
            ObjectMapper json,
            Clock clock) {
        this.jdbc = jdbc;
        this.suppressions = suppressions;
        this.storage = storage;
        this.audit = audit;
        this.notifier = notifier;
        this.tx = new TransactionTemplate(transactions);
        this.json = json;
        this.clock = clock;
    }

    /** After a restart, imports that were being read are queued again (and read from the start). */
    public int resumeInterrupted() {
        return jdbc.update("update suppression_import set status = 'QUEUED', rows_read = 0, added_count = 0,"
                + " already_count = 0, invalid_count = 0, invalid_sample = '[]', version = version + 1"
                + " where status = 'RUNNING'");
    }

    /** Reads the oldest waiting import to its end. @return false when none was waiting */
    public boolean runNext() {
        Optional<UUID> next = claim(
                "update suppression_import set status = 'RUNNING', started_at = coalesce(started_at, ?),"
                        + " version = version + 1 where id = (select id from suppression_import where status = 'QUEUED'"
                        + " order by created_at limit 1 for update skip locked) returning id",
                Timestamp.from(Instant.now(clock)));
        next.ifPresent(id -> run(id, true));
        return next.isPresent();
    }

    /** Reads this import now, in the caller's thread (small files), if it is still waiting. */
    public void runNow(UUID id) {
        claim(
                        "update suppression_import set status = 'RUNNING', started_at = ?, version = version + 1"
                                + " where id = ? and status = 'QUEUED' returning id",
                        Timestamp.from(Instant.now(clock)),
                        id)
                .ifPresent(claimed -> run(claimed, false));
    }

    private Optional<UUID> claim(String sql, Object... args) {
        List<UUID> ids = tx.execute(s -> jdbc.query(sql, (rs, i) -> rs.getObject(1, UUID.class), args));
        return ids == null || ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }

    private record Job(
            UUID id,
            String fileName,
            String fileKey,
            FileType type,
            SuppressionReason reason,
            String note,
            UUID actorId,
            String actorName,
            String actorEmail) {}

    /** What has been read so far. */
    private static final class Tally {
        int rows;
        int added;
        int already;
        int invalid;
        final List<InvalidRow> sample = new ArrayList<>();
    }

    private void run(UUID id, boolean notify) {
        Job job = load(id);
        Tally t = new Tally();
        String status = "DONE";
        String message = null;
        try (InputStream in = storage.open(job.fileKey()).orElseThrow(() -> new UnreadableFile("The file is gone"));
                FileRows rows = FileRows.open(job.type(), in)) {
            FileRow row = rows.next();
            while (row != null && row.blank()) {
                row = rows.next();
            }
            Layout layout = row == null ? null : SuppressionImports.layout(row);
            if (layout == null) {
                throw new UnreadableFile("No column holds email addresses");
            }
            if (layout.header()) {
                row = rows.next();
            }
            Map<SuppressionReason, Set<String>> batch = new EnumMap<>(SuppressionReason.class);
            int inBatch = 0;
            for (; row != null; row = rows.next()) {
                if (row.blank()) {
                    continue;
                }
                t.rows++;
                String raw = row.cell(layout.email());
                String email = Suppressions.normalize(raw);
                if (email == null) {
                    t.invalid++;
                    if (t.sample.size() < SAMPLE) {
                        t.sample.add(
                                new InvalidRow(row.number(), raw == null ? "" : SuppressionImports.clip(raw, 200)));
                    }
                    continue;
                }
                SuppressionReason reason = layout.reason() < 0
                        ? job.reason()
                        : SuppressionImports.reasonOf(row.cell(layout.reason()), job.reason());
                if (batch.computeIfAbsent(reason, r -> new LinkedHashSet<>()).add(email)) {
                    inBatch++;
                }
                if (inBatch >= BATCH) {
                    save(job, batch, t);
                    batch.clear();
                    inBatch = 0;
                }
            }
            save(job, batch, t);
        } catch (UnreadableFile e) {
            status = "FAILED";
            message = e.getMessage();
        } catch (IOException e) {
            status = "FAILED";
            message = "The file could not be read";
        } catch (RuntimeException e) {
            log.error("Suppression import {} stopped", id, e);
            status = "FAILED";
            message = "The import stopped because of an unexpected error";
        }
        finish(job, t, status, message, notify);
    }

    /** One transaction: the batch's addresses, as the uploader, and the counts so far. */
    private void save(Job job, Map<SuppressionReason, Set<String>> batch, Tally t) {
        try (ActorContext.Scope ignored = ActorContext.bind(job.actorId(), job.actorName())) {
            tx.executeWithoutResult(s -> AuditPause.during(() -> {
                for (Map.Entry<SuppressionReason, Set<String>> e : batch.entrySet()) {
                    AddOutcome o = suppressions.add(e.getValue(), e.getKey(), Source.IMPORT, job.note());
                    t.added += o.added().size();
                    t.already += o.already();
                }
                progress(job.id(), t);
                return null;
            }));
        }
    }

    private void progress(UUID id, Tally t) {
        jdbc.update(
                "update suppression_import set rows_read = ?, added_count = ?, already_count = ?, invalid_count = ?,"
                        + " invalid_sample = cast(? as jsonb), version = version + 1 where id = ?",
                t.rows,
                t.added,
                t.already,
                t.invalid,
                write(t.sample),
                id);
    }

    private void finish(Job job, Tally t, String status, String message, boolean notify) {
        tx.executeWithoutResult(s -> {
            Instant now = Instant.now(clock);
            progress(job.id(), t);
            jdbc.update(
                    "update suppression_import set status = ?, message = ?, file_key = null, finished_at = ?,"
                            + " version = version + 1 where id = ?",
                    status,
                    message == null ? null : SuppressionImports.clip(message, 500),
                    Timestamp.from(now),
                    job.id());
            Map<String, FieldChange> changes = new LinkedHashMap<>();
            changes.put("file", new FieldChange(null, job.fileName()));
            changes.put("reason", new FieldChange(null, job.reason().label()));
            changes.put("status", new FieldChange(null, status));
            changes.put("added", new FieldChange(null, t.added));
            changes.put("already", new FieldChange(null, t.already));
            changes.put("invalid", new FieldChange(null, t.invalid));
            audit.publish(new AuditEvent(
                    UuidV7.generate(),
                    AuditAction.CREATE,
                    "SuppressionImport",
                    job.id().toString(),
                    job.actorId(),
                    null,
                    now,
                    changes,
                    job.actorName()));
            if (notify) {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("file", job.fileName());
                params.put("added", String.valueOf(t.added));
                params.put("already", String.valueOf(t.already));
                params.put("invalid", String.valueOf(t.invalid));
                if (message != null) {
                    params.put("reason", message);
                }
                notifier.notify(
                        "FAILED".equals(status) ? FAILED : FINISHED,
                        new Recipient(job.actorId(), job.actorEmail(), job.actorName()),
                        params,
                        "/deliverability/suppression?import=" + job.id());
            }
        });
        storage.delete(job.fileKey());
        log.info("Suppression import {} ended: {}", job.id(), status);
    }

    private Job load(UUID id) {
        return jdbc.queryForObject(
                "select * from suppression_import where id = ?",
                (rs, i) -> {
                    Map<String, String> actor = read(rs.getString("actor"));
                    return new Job(
                            id,
                            rs.getString("file_name"),
                            rs.getString("file_key"),
                            FileType.valueOf(rs.getString("file_type")),
                            SuppressionReason.valueOf(rs.getString("reason")),
                            rs.getString("note"),
                            rs.getObject("created_by", UUID.class),
                            actor.getOrDefault("name", rs.getString("owner_name")),
                            actor.get("email"));
                },
                id);
    }

    private Map<String, String> read(String value) {
        try {
            return json.readValue(value, new TypeReference<Map<String, String>>() {});
        } catch (IOException e) {
            return Map.of();
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
