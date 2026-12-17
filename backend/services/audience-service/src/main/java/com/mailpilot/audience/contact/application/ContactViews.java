package com.mailpilot.audience.contact.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the contact APIs return (never entities). */
public final class ContactViews {

    private ContactViews() {}

    public record TagRef(UUID id, String name, String color) {}

    /** A list the contact is on. */
    public record ListRef(UUID id, String name, Instant addedAt) {}

    /** A group the contact is in. */
    public record GroupRef(UUID id, String name, String color, Instant addedAt) {}

    /** A row of the contact list. */
    public record ContactRow(
            UUID id,
            String email,
            String firstName,
            String lastName,
            String phone,
            String company,
            String jobTitle,
            String country,
            String state,
            String city,
            String status,
            List<TagRef> tags,
            Map<String, Object> custom,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt) {}

    public record ContactView(
            UUID id,
            String email,
            String firstName,
            String lastName,
            String phone,
            String company,
            String jobTitle,
            String country,
            String state,
            String city,
            LocalDate dateOfBirth,
            String status,
            Instant statusChangedAt,
            String source,
            Instant consentAt,
            List<TagRef> tags,
            List<ListRef> lists,
            List<GroupRef> groups,
            Map<String, Object> custom,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    public record DeletedContact(UUID id, String email, String name, Instant deletedAt, Instant removedForGoodAt) {}

    public record StatusChangeView(
            UUID id, String fromStatus, String toStatus, String reason, Instant changedAt, String changedByName) {}

    public record Owner(UUID id, String name) {}

    /** What the list's filter controls offer. */
    public record FilterOptions(List<String> statuses, List<String> countries, List<Owner> owners, List<TagRef> tags) {}

    /** The standard attributes and custom values a person enters. */
    public record ContactInput(
            String email,
            String firstName,
            String lastName,
            String phone,
            String company,
            String jobTitle,
            String country,
            String state,
            String city,
            LocalDate dateOfBirth,
            Map<String, Object> custom) {}

    /** A custom field condition from the list's filters: {@code key:op:value}. */
    public record CustomFilter(String key, String operator, String value) {

        /** Conditions as the list's {@code cf} parameters give them; the value may contain ':'. */
        public static List<CustomFilter> parse(List<String> raw) {
            if (raw == null) {
                return List.of();
            }
            if (raw.size() > 20) {
                throw invalid("At most 20 custom field conditions");
            }
            return raw.stream()
                    .map(s -> {
                        String[] parts = s.split(":", 3);
                        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank()) {
                            throw invalid("Custom field conditions look like key:op:value");
                        }
                        return new CustomFilter(parts[0].trim(), parts[1].trim(), parts[2]);
                    })
                    .toList();
        }

        private static BadRequestException invalid(String message) {
            return new BadRequestException(
                    ErrorCodes.INVALID_QUERY,
                    message,
                    List.of(new ApiFieldError("cf", "INVALID_CUSTOM_FILTER", message)));
        }
    }

    /** @param conflicts addresses another live contact now has; those contacts stay deleted */
    public record RestoreResult(int restored, List<String> conflicts, int skipped) {}
}
