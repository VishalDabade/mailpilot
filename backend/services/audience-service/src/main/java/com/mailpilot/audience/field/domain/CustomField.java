package com.mailpilot.audience.field.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A contact attribute an administrator adds. The key and the type never change once made, so stored
 * values always match the field.
 */
@Entity
@Table(name = "custom_field")
public class CustomField extends AuditedEntity {

    @Column(name = "field_key", nullable = false, updatable = false, length = 40)
    private String key;

    @Column(nullable = false, length = 100)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private FieldType type;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> choices = new ArrayList<>();

    @Column(nullable = false)
    private boolean required;

    @Column(nullable = false)
    private int position;

    /** Whether the Add / Edit contact form shows it; a hidden field is never required. */
    @Column(nullable = false)
    private boolean shown = true;

    protected CustomField() {}

    public CustomField(String key, String label, FieldType type, List<String> choices, boolean required, int position) {
        this.key = key;
        this.type = type;
        this.position = position;
        change(label, choices, required);
    }

    public void change(String newLabel, List<String> newChoices, boolean isRequired) {
        this.label = newLabel;
        this.choices = type == FieldType.CHOICE ? new ArrayList<>(newChoices) : new ArrayList<>();
        this.required = isRequired;
        if (isRequired) {
            this.shown = true;
        }
    }

    /** Sets how the contact form shows it; a hidden field is never required. */
    public void showOnForm(boolean isShown, boolean isRequired, int newPosition) {
        this.shown = isShown;
        this.required = isShown && isRequired;
        this.position = newPosition;
    }

    public void moveTo(int newPosition) {
        this.position = newPosition;
    }

    public String getKey() {
        return key;
    }

    public String getLabel() {
        return label;
    }

    public FieldType getType() {
        return type;
    }

    public List<String> getChoices() {
        return List.copyOf(choices);
    }

    public boolean isRequired() {
        return required;
    }

    public boolean isShown() {
        return shown;
    }

    public int getPosition() {
        return position;
    }
}
