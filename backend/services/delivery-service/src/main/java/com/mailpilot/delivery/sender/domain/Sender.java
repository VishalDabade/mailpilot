package com.mailpilot.delivery.sender.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * A sender (D-01): a From name and address with an optional reply-to address. It belongs to the sending
 * domain of its address when that domain is added (needed only when verified domains are required).
 */
@Entity
@Table(name = "sender")
public class Sender extends AuditedEntity {

    @Column(nullable = false, length = 320, updatable = false)
    private String email;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "reply_to", length = 320)
    private String replyTo;

    /** The sending domain of its address, when that domain is added. */
    @Column(name = "domain_id")
    private UUID domainId;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    protected Sender() {}

    public static Sender create(String email, String name, String replyTo, UUID domainId) {
        Sender s = new Sender();
        s.email = email;
        s.domainId = domainId;
        s.change(name, replyTo);
        return s;
    }

    public void change(String newName, String newReplyTo) {
        name = newName;
        replyTo = newReplyTo;
    }

    public void makeDefault(boolean on) {
        isDefault = on;
    }

    public String getEmail() {
        return email;
    }

    public String getName() {
        return name;
    }

    public String getReplyTo() {
        return replyTo;
    }

    public UUID getDomainId() {
        return domainId;
    }

    public boolean isDefault() {
        return isDefault;
    }
}
