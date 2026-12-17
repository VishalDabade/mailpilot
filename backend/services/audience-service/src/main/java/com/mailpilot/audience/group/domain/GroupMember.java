package com.mailpilot.audience.group.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * A contact in a group. Written and removed in bulk by {@link GroupMemberRepository}; the entity exists
 * so queries (such as the contact list's {@code groupId} filter) can refer to it.
 */
@Entity
@Table(name = "group_member")
public class GroupMember {

    /** How a contact came into a group. */
    public enum Source {
        MANUAL,
        LIST,
        COPY,
        MOVE,
        IMPORT,
        API
    }

    @Embeddable
    public record Key(
            @Column(name = "group_id", nullable = false) UUID groupId,
            @Column(name = "contact_id", nullable = false) UUID contactId)
            implements Serializable {}

    @EmbeddedId
    private Key key;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected GroupMember() {}

    public UUID groupId() {
        return key.groupId();
    }

    public UUID contactId() {
        return key.contactId();
    }

    public Instant getAddedAt() {
        return addedAt;
    }
}
