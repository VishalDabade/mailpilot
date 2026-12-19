package com.mailpilot.audience.segment.application;

import com.mailpilot.audience.segment.application.SqlParts.SqlPart;
import com.mailpilot.audience.segment.domain.SegmentKind;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the segment APIs return (never entities). */
public final class SegmentViews {

    private SegmentViews() {}

    /**
     * A row of the Segments page. Counts are of live contacts in the caller's reach.
     *
     * @param conditions how many conditions the rules have
     * @param eligible of the contacts, those who can receive email: subscribed and not suppressed
     */
    public record SegmentRow(
            UUID id,
            String name,
            String description,
            SegmentKind kind,
            int conditions,
            long contacts,
            long eligible,
            Instant snapshotAt,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt) {}

    /** @param problems conditions that no longer make sense (say on a deleted field); they match no one */
    public record SegmentView(
            UUID id,
            String name,
            String description,
            SegmentKind kind,
            SegmentRule definition,
            int conditions,
            long contacts,
            long eligible,
            Instant snapshotAt,
            List<String> problems,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    /** For pickers. */
    public record SegmentOption(UUID id, String name, SegmentKind kind) {}

    /** A campaign sent, for engagement conditions (T-04). */
    public record CampaignOption(UUID id, String name, java.time.Instant sentAt) {}

    /**
     * How many contacts match.
     *
     * @param byStatus how many per status; subscribed contacts on the suppression list count as SUPPRESSED
     * @param eligible subscribed and not suppressed: who can receive email
     */
    public record SegmentCount(long matching, long eligible, Map<String, Long> byStatus) {}

    /** One matching contact. */
    public record SegmentContact(
            UUID id,
            String email,
            String firstName,
            String lastName,
            String company,
            String status,
            String ownerName) {}

    /** The count and the first matching contacts (none without the right to see contacts). */
    public record Preview(SegmentCount count, List<SegmentContact> contacts) {}

    /** A segment as the recipient picker uses it: by name, with its contacts as a SQL condition on {@code k}. */
    public record SegmentUse(UUID id, String name, long contacts, SqlPart predicate) {}
}
