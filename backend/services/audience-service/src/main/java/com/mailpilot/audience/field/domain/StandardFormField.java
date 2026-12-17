package com.mailpilot.audience.field.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * How one built-in contact attribute (first name, phone, ...) appears on the Add / Edit contact form:
 * shown or not, required or not, and its place. Email has no row: it is always shown and required.
 */
@Entity
@Table(name = "contact_form_field")
public class StandardFormField {

    @Id
    @Column(name = "field_key", length = 20)
    private String key;

    @Column(nullable = false)
    private boolean shown;

    @Column(nullable = false)
    private boolean required;

    @Column(nullable = false)
    private int position;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    protected StandardFormField() {}

    /** Sets everything; a hidden field is never required. */
    public void set(boolean isShown, boolean isRequired, int newPosition, Instant at, UUID by) {
        this.shown = isShown;
        this.required = isShown && isRequired;
        this.position = newPosition;
        this.updatedAt = at;
        this.updatedBy = by;
    }

    public String getKey() {
        return key;
    }

    public boolean isShown() {
        return shown;
    }

    public boolean isRequired() {
        return required;
    }

    public int getPosition() {
        return position;
    }
}
