package com.mailpilot.delivery.provider.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A test email that was sent, or tried: for the hourly limit and to show what happened. Never changes. */
@Entity
@Table(name = "test_email")
public class TestEmail {

    @Id
    private UUID id;

    @Column(name = "sent_by", nullable = false, updatable = false)
    private UUID sentBy;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    @Column(name = "provider_id", updatable = false)
    private UUID providerId;

    @Column(name = "sender_id", updatable = false)
    private UUID senderId;

    @Column(nullable = false, length = 2000, updatable = false)
    private String recipients;

    @Column(nullable = false, length = 300, updatable = false)
    private String subject;

    @Column(nullable = false, updatable = false)
    private boolean ok;

    @Column(length = 500, updatable = false)
    private String error;

    protected TestEmail() {}

    // Checkstyle ParameterNumber: factory for a new record: one parameter per required column.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public static TestEmail of(
            UUID sentBy,
            Instant sentAt,
            UUID providerId,
            UUID senderId,
            String recipients,
            String subject,
            String error) {
        TestEmail t = new TestEmail();
        t.id = UuidV7.generate();
        t.sentBy = sentBy;
        t.sentAt = sentAt;
        t.providerId = providerId;
        t.senderId = senderId;
        t.recipients = recipients.length() > 2000 ? recipients.substring(0, 2000) : recipients;
        t.subject = subject.length() > 300 ? subject.substring(0, 300) : subject;
        t.ok = error == null;
        t.error = error == null || error.length() <= 500 ? error : error.substring(0, 500);
        return t;
    }

    public UUID getId() {
        return id;
    }
}
