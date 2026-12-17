package com.mailpilot.audience.bulk.domain;

/** What a bulk action does to each contact. */
public enum BulkActionType {
    STATUS,
    ADD_TAGS,
    REMOVE_TAGS,
    SET_FIELD,
    OWNER,
    DELETE,
    ADD_TO_LIST,
    REMOVE_FROM_LIST,
    MOVE_TO_LIST,
    ADD_TO_GROUP,
    REMOVE_FROM_GROUP,
    MOVE_TO_GROUP,
    /** Put the contacts' addresses on the suppression list. */
    SUPPRESS
}
