package com.mailpilot.audience.list.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * A contact on a list. Written and removed in bulk by {@link ListMemberRepository}; the entity exists so
 * queries (such as the contact list's {@code listId} filter) can refer to it.
 */
@Entity
@Table(name = "list_member")
public class ListMember {

    @Embeddable
    public record Key(
            @Column(name = "list_id", nullable = false) UUID listId,
            @Column(name = "contact_id", nullable = false) UUID contactId)
            implements Serializable {}

    @EmbeddedId
    private Key key;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    @Column(name = "added_by", nullable = false)
    private UUID addedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private MemberSource source;

    protected ListMember() {}

    public UUID listId() {
        return key.listId();
    }

    public UUID contactId() {
        return key.contactId();
    }

    public Instant getAddedAt() {
        return addedAt;
    }

    public MemberSource getSource() {
        return source;
    }
}
