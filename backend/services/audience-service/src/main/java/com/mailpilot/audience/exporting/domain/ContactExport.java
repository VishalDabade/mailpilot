package com.mailpilot.audience.exporting.domain;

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
 * One export of contacts to a file: which contacts, which columns, the format, and how the run went.
 * The run is updated with queries, not through the entity.
 */
@Entity
@Table(name = "contact_export")
public class ContactExport {

    public enum Format {
        CSV,
        XLSX
    }

    @Id
    private UUID id;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 4)
    private Format format;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> columns = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> criteria = new LinkedHashMap<>();

    @Column(nullable = false, length = 300)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private ExportStatus status;

    @Column(name = "total_rows")
    private Integer totalRows;

    @Column(name = "written_rows", nullable = false)
    private int writtenRows;

    @Column(name = "file_key", length = 300)
    private String fileKey;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(length = 500)
    private String message;

    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    @Column(name = "owner_email", length = 254)
    private String ownerEmail;

    @Column(nullable = false)
    private boolean notify;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Version
    private Long version;

    protected ContactExport() {}

    /** A new export, waiting to run; {@code notify} when it runs in the background. */
    // Checkstyle ParameterNumber: factory for a new record: one parameter per required column.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public static ContactExport queued(
            String fileName,
            Format format,
            List<String> columns,
            Map<String, Object> criteria,
            String description,
            int totalRows,
            boolean notify,
            UUID by,
            String byName,
            String byEmail,
            Instant at) {
        ContactExport e = new ContactExport();
        e.id = UuidV7.generate();
        e.fileName = fileName;
        e.format = format;
        e.columns = new ArrayList<>(columns);
        e.criteria = new LinkedHashMap<>(criteria);
        e.description = description.length() > 300 ? description.substring(0, 300) : description;
        e.status = ExportStatus.QUEUED;
        e.totalRows = totalRows;
        e.notify = notify;
        e.createdBy = by;
        e.ownerName = byName;
        e.ownerEmail = byEmail;
        e.createdAt = at;
        return e;
    }

    public UUID getId() {
        return id;
    }

    public String getFileName() {
        return fileName;
    }

    public Format getFormat() {
        return format;
    }

    public List<String> getColumns() {
        return List.copyOf(columns);
    }

    public Map<String, Object> getCriteria() {
        return criteria;
    }

    public String getDescription() {
        return description;
    }

    public ExportStatus getStatus() {
        return status;
    }

    public Integer getTotalRows() {
        return totalRows;
    }

    public int getWrittenRows() {
        return writtenRows;
    }

    public String getFileKey() {
        return fileKey;
    }

    public Long getFileSize() {
        return fileSize;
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

    public boolean isNotify() {
        return notify;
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

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
