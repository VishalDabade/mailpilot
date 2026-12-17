package com.mailpilot.audience.field.domain;

/** What a custom field holds. */
public enum FieldType {
    TEXT,
    NUMBER,
    /** A day, stored as yyyy-MM-dd. */
    DATE,
    BOOLEAN,
    /** One of the field's choices. */
    CHOICE
}
