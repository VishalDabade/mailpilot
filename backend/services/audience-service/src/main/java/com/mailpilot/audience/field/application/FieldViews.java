package com.mailpilot.audience.field.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the custom field APIs return (never entities). */
public final class FieldViews {

    private FieldViews() {}

    public record FieldView(
            UUID id,
            String key,
            String label,
            String type,
            List<String> choices,
            boolean required,
            boolean shown,
            int position,
            long version,
            Instant createdAt) {}

    /** What a person enters when adding or changing a field; type only counts when adding. */
    public record FieldInput(String label, String type, List<String> choices, boolean required) {}
}
