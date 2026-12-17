package com.mailpilot.audience.list.application;

import java.time.Instant;
import java.util.UUID;

/** What the list APIs return (never entities). */
public final class ListViews {

    private ListViews() {}

    /** A row of the Lists page; {@code contacts} counts live contacts only. */
    public record ListRow(
            UUID id,
            String name,
            String description,
            long contacts,
            long subscribed,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt) {}

    public record ListView(
            UUID id,
            String name,
            String description,
            long contacts,
            long subscribed,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    /** For pickers. */
    public record ListOption(UUID id, String name) {}

    public record DeletedList(UUID id, String name, Instant deletedAt, Instant removedForGoodAt) {}

    /**
     * The result of adding contacts.
     *
     * @param added put on the list now
     * @param alreadyOn were on it already
     * @param skipped deleted, unknown or out of the caller's reach
     */
    public record AddResult(int added, int alreadyOn, int skipped) {}

    /**
     * @param removed taken off the list
     * @param notOnList were not on it (or are out of the caller's reach)
     */
    public record RemoveResult(int removed, int notOnList) {}

    /**
     * @param moved taken off this list; each is now on the other one
     * @param alreadyOnTarget of those moved, how many were on the other list already
     * @param notOnList were not on this list (or are out of the caller's reach)
     */
    public record MoveResult(int moved, int alreadyOnTarget, int notOnList) {}
}
