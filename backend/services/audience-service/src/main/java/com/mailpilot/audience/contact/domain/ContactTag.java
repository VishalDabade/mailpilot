package com.mailpilot.audience.contact.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** A tag on a contact. */
@Entity
@Table(name = "contact_tag")
public class ContactTag {

    @Embeddable
    public record Key(
            @Column(name = "contact_id", nullable = false) UUID contactId,
            @Column(name = "tag_id", nullable = false) UUID tagId)
            implements Serializable {}

    @EmbeddedId
    private Key key;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    @Column(name = "added_by", nullable = false)
    private UUID addedBy;

    protected ContactTag() {}

    public ContactTag(UUID contactId, UUID tagId, Instant at, UUID by) {
        this.key = new Key(contactId, tagId);
        this.addedAt = at;
        this.addedBy = by;
    }

    public UUID contactId() {
        return key.contactId();
    }

    public UUID tagId() {
        return key.tagId();
    }

    public Instant getAddedAt() {
        return addedAt;
    }
}
