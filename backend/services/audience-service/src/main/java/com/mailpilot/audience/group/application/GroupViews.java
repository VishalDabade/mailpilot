package com.mailpilot.audience.group.application;

import java.time.Instant;
import java.util.UUID;

/** What the group APIs return (never entities). */
public final class GroupViews {

    private GroupViews() {}

    /** A row of the Groups page; {@code contacts} counts live contacts only. */
    public record GroupRow(
            UUID id,
            String name,
            String description,
            String category,
            String color,
            String status,
            long contacts,
            long subscribed,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt) {}

    public record GroupView(
            UUID id,
            String name,
            String description,
            String category,
            String color,
            String status,
            long contacts,
            long subscribed,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    /** What a person sets on a group. */
    public record GroupInput(String name, String description, String category, String color, String status) {}

    /** For pickers. */
    public record GroupOption(UUID id, String name, String color, String status) {}

    public record DeletedGroup(UUID id, String name, Instant deletedAt, Instant removedForGoodAt) {}

    /**
     * @param added put in the group now
     * @param alreadyIn were in it already
     * @param skipped deleted, unknown or out of the caller's reach
     */
    public record AddResult(long added, long alreadyIn, long skipped) {}

    /**
     * @param removed taken out of the group
     * @param notInGroup were not in it (or are out of the caller's reach)
     */
    public record RemoveResult(long removed, long notInGroup) {}

    /**
     * @param moved taken out of this group; each is now in the other one
     * @param alreadyInTarget of those moved, how many were in the other group already
     * @param notInGroup were not in this group (or are out of the caller's reach)
     */
    public record MoveResult(long moved, long alreadyInTarget, long notInGroup) {}
}
