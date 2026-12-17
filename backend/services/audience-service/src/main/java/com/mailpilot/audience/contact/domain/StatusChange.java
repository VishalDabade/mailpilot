package com.mailpilot.audience.contact.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One change of a contact's status: from, to, who and why. Never changed afterwards. */
@Entity
@Table(name = "contact_status_change")
public class StatusChange {

    @Id
    private UUID id;

    @Column(name = "contact_id", nullable = false)
    private UUID contactId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 16)
    private ContactStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 16)
    private ContactStatus toStatus;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    @Column(name = "changed_by", nullable = false)
    private UUID changedBy;

    @Column(name = "changed_by_name", nullable = false, length = 200)
    private String changedByName;

    protected StatusChange() {}

    public StatusChange(
            UUID contactId, ContactStatus from, ContactStatus to, String reason, Instant at, UUID by, String byName) {
        this.id = UuidV7.generate();
        this.contactId = contactId;
        this.fromStatus = from;
        this.toStatus = to;
        this.reason = reason;
        this.changedAt = at;
        this.changedBy = by;
        this.changedByName = byName;
    }

    public UUID getId() {
        return id;
    }

    public UUID getContactId() {
        return contactId;
    }

    public ContactStatus getFromStatus() {
        return fromStatus;
    }

    public ContactStatus getToStatus() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public Instant getChangedAt() {
        return changedAt;
    }

    public UUID getChangedBy() {
        return changedBy;
    }

    public String getChangedByName() {
        return changedByName;
    }
}
