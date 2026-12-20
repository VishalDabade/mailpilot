package com.mailpilot.audience.importing.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One import of a contact file: the file, how its columns map to contact fields, the choices made, and
 * the progress of the background run. Not audited row by row: the run records one audit event when it
 * ends, with what it did.
 */
@Entity
@Table(name = "contact_import")
public class ContactImport {

    public enum FileType {
        CSV,
        XLSX
    }

    @Id
    private UUID id;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "file_key", length = 300)
    private String fileKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "file_type", nullable = false, length = 4)
    private FileType fileType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> columns = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<List<String>> sample = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ImportStatus status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, String> mapping;

    @Column(length = 6)
    private String duplicates;

    @Column(name = "contact_status", length = 16)
    private String contactStatus;

    @Column(name = "consent_at")
    private Instant consentAt;

    @Column(name = "list_id")
    private UUID listId;

    @Column(name = "group_id")
    private UUID groupId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tag_ids", nullable = false, columnDefinition = "jsonb")
    private List<UUID> tagIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> plan;

    @Column(name = "total_rows")
    private Integer totalRows;

    /** The last file row handled, numbered as a spreadsheet shows it (the header is row 1). */
    @Column(name = "next_row", nullable = false)
    private int nextRow;

    @Column(name = "created_count", nullable = false)
    private int createdCount;

    @Column(name = "updated_count", nullable = false)
    private int updatedCount;

    @Column(name = "skipped_count", nullable = false)
    private int skippedCount;

    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    @Column(name = "cancel_requested", nullable = false)
    private boolean cancelRequested;

    @Column(length = 500)
    private String message;

    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    @Column(name = "owner_email", length = 254)
    private String ownerEmail;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "queued_at")
    private Instant queuedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Version
    private Long version;

    protected ContactImport() {}

    // Checkstyle ParameterNumber: factory for a new record: one parameter per required column.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public static ContactImport uploaded(
            String fileName,
            String fileKey,
            FileType type,
            long size,
            List<String> columns,
            List<List<String>> sample,
            UUID by,
            String byName,
            String byEmail,
            Instant at) {
        ContactImport i = new ContactImport();
        i.id = UuidV7.generate();
        i.fileName = fileName;
        i.fileKey = fileKey;
        i.fileType = type;
        i.fileSize = size;
        i.columns = new ArrayList<>(columns);
        i.sample = new ArrayList<>(sample);
        i.status = ImportStatus.UPLOADED;
        i.createdBy = by;
        i.ownerName = byName;
        i.ownerEmail = byEmail;
        i.createdAt = at;
        return i;
    }

    /** What the importer chose; the run starts when a worker picks it up. */
    public record Choices(
            Map<String, String> mapping,
            String duplicates,
            String contactStatus,
            Instant consentAt,
            UUID listId,
            UUID groupId,
            List<UUID> tagIds,
            Map<String, Object> plan) {}

    public void queue(Choices c, Instant at) {
        mapping = new LinkedHashMap<>(c.mapping());
        duplicates = c.duplicates();
        contactStatus = c.contactStatus();
        consentAt = c.consentAt();
        listId = c.listId();
        groupId = c.groupId();
        tagIds = new ArrayList<>(c.tagIds());
        plan = new LinkedHashMap<>(c.plan());
        status = ImportStatus.QUEUED;
        queuedAt = at;
    }

    public UUID getId() {
        return id;
    }

    public String getFileName() {
        return fileName;
    }

    public String getFileKey() {
        return fileKey;
    }

    public FileType getFileType() {
        return fileType;
    }

    public long getFileSize() {
        return fileSize;
    }

    public List<String> getColumns() {
        return List.copyOf(columns);
    }

    public List<List<String>> getSample() {
        return sample;
    }

    public ImportStatus getStatus() {
        return status;
    }

    public Map<String, String> getMapping() {
        return mapping == null ? Map.of() : Map.copyOf(mapping);
    }

    public String getDuplicates() {
        return duplicates;
    }

    public String getContactStatus() {
        return contactStatus;
    }

    public Instant getConsentAt() {
        return consentAt;
    }

    public UUID getListId() {
        return listId;
    }

    public UUID getGroupId() {
        return groupId;
    }

    public List<UUID> getTagIds() {
        return List.copyOf(tagIds);
    }

    public Map<String, Object> getPlan() {
        return plan;
    }

    public Integer getTotalRows() {
        return totalRows;
    }

    public int getNextRow() {
        return nextRow;
    }

    public int getCreatedCount() {
        return createdCount;
    }

    public int getUpdatedCount() {
        return updatedCount;
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public int getFailedCount() {
        return failedCount;
    }

    public boolean isCancelRequested() {
        return cancelRequested;
    }

    public String getMessage() {
        return message;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Long getVersion() {
        return version;
    }
}
