package com.mailpilot.audience.bulk.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the bulk action APIs take and return (never entities). */
public final class BulkViews {

    private BulkViews() {}

    /**
     * One action for chosen contacts ({@code contactIds}, up to 1,000) or, without them, for every
     * contact the contact list's filters find.
     *
     * @param params by action: STATUS {status, reason, consent}; ADD_TAGS and REMOVE_TAGS {tagIds};
     *     SET_FIELD {field, value}; OWNER {ownerId, ownerName}; DELETE {}; ADD_TO_LIST and
     *     REMOVE_FROM_LIST {listId}; MOVE_TO_LIST {fromListId, toListId}; the same for groups with
     *     groupId, fromGroupId and toGroupId
     */
    public record BulkInput(String action, Map<String, Object> params, List<UUID> contactIds) {}

    public record BulkView(
            UUID id,
            String action,
            String description,
            String selection,
            String status,
            int total,
            int processed,
            int changed,
            int skipped,
            String message,
            boolean cancelRequested,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt) {}
}
