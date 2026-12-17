package com.mailpilot.audience.exporting.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the export screens show and send. */
public final class ExportViews {

    private ExportViews() {}

    /**
     * One export.
     *
     * @param downloadable the file is ready and still kept
     */
    public record ExportView(
            UUID id,
            String fileName,
            String format,
            String description,
            List<String> columns,
            String status,
            Integer totalRows,
            int writtenRows,
            Long fileSize,
            String message,
            boolean downloadable,
            UUID createdBy,
            String ownerName,
            Instant createdAt,
            Instant finishedAt,
            Instant expiresAt) {}

    /**
     * What to export; which contacts come from the contact list's filters, unless contacts are chosen.
     *
     * @param format CSV or XLSX
     * @param columns "email", "firstName", …, "tags", "lists", "groups", "custom:&lt;key&gt;"
     * @param contactIds chosen contacts (at most 1,000), instead of the filters
     */
    public record ExportInput(String format, List<String> columns, List<UUID> contactIds) {}

    /** A column the exporter can choose. */
    public record ColumnOption(String key, String label) {}
}
