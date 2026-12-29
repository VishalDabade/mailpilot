package com.mailpilot.audience.suppression.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.contact.application.Suppressions;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.importing.application.FileRows;
import com.mailpilot.audience.importing.application.FileRows.FileRow;
import com.mailpilot.audience.importing.application.FileRows.UnreadableFile;
import com.mailpilot.audience.importing.domain.ContactImport.FileType;
import com.mailpilot.audience.suppression.application.SuppressionViews.InvalidRow;
import com.mailpilot.audience.suppression.application.SuppressionViews.SuppressionImportView;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.storage.StoredFile;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import java.io.IOException;
import java.io.InputStream;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bulk suppression import (module.md 18): a .csv or .xlsx file of addresses, kept in local storage
 * and read in the background. The address column is found from its title (or the first column when the
 * file has no titles); an optional "Reason" column overrides the reason chosen for the whole file.
 */
@Service
public class SuppressionImports {

    public static final long MAX_FILE_BYTES = 20L * 1024 * 1024;
    static final String STORAGE_AREA = "suppression-imports";

    /** Column titles taken for the address and the reason, lower case. */
    static final Set<String> EMAIL_TITLES =
            Set.of("email", "e-mail", "email address", "e-mail address", "mail", "address", "emailaddress");

    static final Set<String> REASON_TITLES = Set.of("reason", "suppression reason", "type");

    private final JdbcTemplate jdbc;
    private final FileStorage storage;
    private final ObjectMapper json;
    private final Clock clock;

    public SuppressionImports(JdbcTemplate jdbc, FileStorage storage, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.json = json;
        this.clock = clock;
    }

    /** Where the address and the reason are, and whether the first row holds titles. */
    record Layout(int email, int reason, boolean header) {}

    /** Finds the columns from the first non-blank row; null when no column holds addresses. */
    static Layout layout(FileRow first) {
        int email = -1;
        int reason = -1;
        for (int i = 0; i < first.cells().size(); i++) {
            String title = first.cell(i) == null ? "" : first.cell(i).trim().toLowerCase(Locale.ROOT);
            if (email < 0 && EMAIL_TITLES.contains(title)) {
                email = i;
            } else if (reason < 0 && REASON_TITLES.contains(title)) {
                reason = i;
            }
        }
        if (email >= 0) {
            return new Layout(email, reason, true);
        }
        for (int i = 0; i < first.cells().size(); i++) {
            if (Suppressions.normalize(first.cell(i)) != null) {
                return new Layout(i, -1, false);
            }
        }
        return null;
    }

    /** The reason a cell names, or the file's reason. */
    static SuppressionReason reasonOf(String cell, SuppressionReason fallback) {
        if (cell == null || cell.isBlank()) {
            return fallback;
        }
        String v = cell.trim().toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ');
        if (v.contains("bounce")) {
            return SuppressionReason.HARD_BOUNCE;
        }
        if (v.contains("complain") || v.contains("spam") || v.contains("abuse")) {
            return SuppressionReason.COMPLAINT;
        }
        if (v.contains("invalid") || v.contains("bad")) {
            return SuppressionReason.INVALID;
        }
        if (v.contains("manual")) {
            return SuppressionReason.MANUAL;
        }
        return fallback;
    }

    /**
     * Keeps the file and queues it; refuses files without an address column. No transaction around it: storing
     * and reading the file (up to 20 MB, in the file store) hold no database connection, and the queueing is a
     * single insert, atomic on its own.
     */
    public SuppressionImportView upload(
            String originalName, long size, InputStream content, String reason, String note) {
        SuppressionReason why = SuppressionService.reason(reason);
        String name =
                originalName == null || originalName.isBlank() ? "suppressions.csv" : clip(originalName.trim(), 255);
        String lower = name.toLowerCase(Locale.ROOT);
        FileType type;
        if (lower.endsWith(".csv") || lower.endsWith(".txt")) {
            type = FileType.CSV;
        } else if (lower.endsWith(".xlsx")) {
            type = FileType.XLSX;
        } else {
            throw rule("FILE_TYPE_NOT_SUPPORTED", "Choose a .csv or .xlsx file");
        }
        if (size > MAX_FILE_BYTES) {
            throw rule("FILE_TOO_LARGE", "The file is larger than 20 MB. Split it into smaller files");
        }
        if (size == 0) {
            throw rule("FILE_EMPTY", "The file is empty");
        }
        StoredFile stored =
                storage.store(STORAGE_AREA, type == FileType.CSV ? "suppressions.csv" : "suppressions.xlsx", content);
        try (InputStream in = storage.open(stored.key()).orElseThrow();
                FileRows rows = FileRows.open(type, in)) {
            FileRow first = rows.next();
            while (first != null && first.blank()) {
                first = rows.next();
            }
            if (first == null) {
                throw rule("FILE_EMPTY", "The file has no rows");
            }
            if (layout(first) == null) {
                throw rule(
                        "NO_EMAIL_COLUMN",
                        "No column holds email addresses. Title it \"Email\", or put the addresses in the first"
                                + " column");
            }
        } catch (UnreadableFile e) {
            storage.delete(stored.key());
            throw rule("FILE_UNREADABLE", e.getMessage());
        } catch (BusinessRuleException e) {
            storage.delete(stored.key());
            throw e;
        } catch (IOException e) {
            storage.delete(stored.key());
            throw rule("FILE_UNREADABLE", "The file could not be read");
        }
        MailPilotPrincipal me = MailPilotSecurity.currentUser().orElseThrow();
        String owner = me.name() == null || me.name().isBlank() ? me.email() : me.name();
        Map<String, Object> actor = new LinkedHashMap<>();
        actor.put("userId", me.userId().toString());
        actor.put("name", owner);
        actor.put("email", me.email());
        UUID id = UuidV7.generate();
        jdbc.update(
                "insert into suppression_import (id, file_name, file_key, file_type, file_size, reason, note, status,"
                        + " actor, owner_name, created_at, created_by) values (?, ?, ?, ?, ?, ?, ?, 'QUEUED',"
                        + " cast(? as jsonb), ?, ?, ?)",
                id,
                name,
                stored.key(),
                type.name(),
                stored.sizeBytes(),
                why.name(),
                note == null || note.isBlank() ? null : clip(note.trim(), 500),
                write(actor),
                owner,
                Timestamp.from(Instant.now(clock)),
                me.userId());
        return get(id);
    }

    /** Newest first; everyone who may import sees every import (the list is company-wide). */
    @Transactional(readOnly = true)
    public Page<SuppressionImportView> history(int page, int size) {
        Long total = jdbc.queryForObject("select count(*) from suppression_import", Long.class);
        List<SuppressionImportView> rows = jdbc.query(
                "select * from suppression_import order by created_at desc, id desc limit ? offset ?",
                mapper(),
                size,
                (long) page * size);
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public SuppressionImportView get(UUID id) {
        return find(id).orElseThrow(() -> NotFoundException.of("Import"));
    }

    Optional<SuppressionImportView> find(UUID id) {
        return jdbc.query("select * from suppression_import where id = ?", mapper(), id).stream()
                .findFirst();
    }

    RowMapper<SuppressionImportView> mapper() {
        return (rs, i) -> new SuppressionImportView(
                rs.getObject("id", UUID.class),
                rs.getString("file_name"),
                rs.getLong("file_size"),
                rs.getString("reason"),
                rs.getString("note"),
                rs.getString("status"),
                rs.getInt("rows_read"),
                rs.getInt("added_count"),
                rs.getInt("already_count"),
                rs.getInt("invalid_count"),
                read(rs.getString("invalid_sample")),
                rs.getString("message"),
                rs.getString("owner_name"),
                rs.getTimestamp("created_at").toInstant(),
                instant(rs.getTimestamp("started_at")),
                instant(rs.getTimestamp("finished_at")));
    }

    private List<InvalidRow> read(String sample) {
        try {
            return json.readValue(sample == null ? "[]" : sample, new TypeReference<List<InvalidRow>>() {});
        } catch (IOException e) {
            return List.of();
        }
    }

    String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static BusinessRuleException rule(String code, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError("file", code, message)));
    }
}
