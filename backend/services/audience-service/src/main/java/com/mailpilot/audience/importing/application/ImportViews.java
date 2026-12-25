package com.mailpilot.audience.importing.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the import screens show and send. */
public final class ImportViews {

    private ImportViews() {}

    /**
     * One import. Before it starts, the file's columns, first rows and the suggested match of columns to
     * fields; afterwards, the choices made and the progress.
     *
     * @param mapping column number ("0", "1", ...) to where its values go
     * @param processedRows rows handled so far (created, updated, skipped or rejected)
     */
    public record ImportView(
            UUID id,
            String fileName,
            String fileType,
            long fileSize,
            String status,
            List<String> columns,
            List<List<String>> sample,
            Map<String, String> mapping,
            String duplicates,
            String contactStatus,
            Ref list,
            Ref group,
            List<UUID> tagIds,
            Integer totalRows,
            int processedRows,
            int created,
            int updated,
            int skipped,
            int failed,
            boolean cancelRequested,
            String message,
            UUID createdBy,
            String ownerName,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt) {}

    public record Ref(UUID id, String name) {}

    /**
     * A rejected row, to correct and import again: its row number in the file, the problem, and its values
     * by field ({@code email}, {@code firstName}, {@code custom.<key>}…); values are empty for rows
     * rejected before they were kept.
     */
    public record RejectedRow(int row, String email, String problem, Map<String, String> values) {}

    /**
     * The importer's choices.
     *
     * @param mapping column number to "email", a contact field, "tags" or "custom:&lt;key&gt;"; columns not
     *     named, or named with an empty target, are left out
     * @param duplicates SKIP leaves known addresses as they are; UPDATE fills in the file's values
     * @param status SUBSCRIBED or UNSUBSCRIBED, for new contacts
     * @param consent the importer confirms everyone new agreed to receive email (needed for SUBSCRIBED)
     */
    public record StartInput(
            Map<String, String> mapping,
            String duplicates,
            String status,
            boolean consent,
            UUID listId,
            UUID groupId,
            List<UUID> tagIds) {}
}
