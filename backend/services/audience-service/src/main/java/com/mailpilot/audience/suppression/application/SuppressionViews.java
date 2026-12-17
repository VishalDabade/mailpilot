package com.mailpilot.audience.suppression.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the suppression APIs return. */
public final class SuppressionViews {

    private SuppressionViews() {}

    /** One address on the list. */
    public record SuppressionRow(
            String email,
            String reason,
            String source,
            String note,
            Instant createdAt,
            UUID createdBy,
            String createdByName) {}

    /** One add or lift, kept after a lift. */
    public record SuppressionEventView(
            UUID id,
            String email,
            String action,
            String reason,
            String source,
            String note,
            Instant occurredAt,
            String actorName) {}

    /**
     * @param added put on the list now
     * @param already on the list already
     * @param invalid what was given that is not an email address
     * @param contactsChanged contacts whose status changed
     */
    public record AddResult(int added, int already, List<String> invalid, int contactsChanged) {}

    /**
     * @param lifted taken off the list
     * @param notOnList given but not on the list
     * @param contactsChanged contacts made unsubscribed
     */
    public record LiftResult(int lifted, int notOnList, int contactsChanged) {}

    /** A row of the file that was not an address. */
    public record InvalidRow(int row, String value) {}

    public record SuppressionImportView(
            UUID id,
            String fileName,
            long fileSize,
            String reason,
            String note,
            String status,
            int rowsRead,
            int added,
            int already,
            int invalid,
            List<InvalidRow> invalidSample,
            String message,
            String ownerName,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt) {}
}
