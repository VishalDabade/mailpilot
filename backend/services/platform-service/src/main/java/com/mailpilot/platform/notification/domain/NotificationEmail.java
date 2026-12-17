package com.mailpilot.platform.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** An email waiting to go out, or the record of one that went (or finally failed). */
@Entity
@Table(name = "notification_email")
public class NotificationEmail {

    public static final String PENDING = "PENDING";
    public static final String SENT = "SENT";
    public static final String FAILED = "FAILED";

    /** Attempts before an email is given up; spread over about a day. */
    public static final int MAX_ATTEMPTS = 8;

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "request_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID userId;

    @Column(nullable = false, length = 60, updatable = false)
    private String kind;

    @Column(name = "to_address", nullable = false, length = 254, updatable = false)
    private String toAddress;

    @Column(name = "to_name", length = 200, updatable = false)
    private String toName;

    @Column(nullable = false, length = 300, updatable = false)
    private String subject;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String body;

    @Column(length = 1000, updatable = false)
    private String link;

    @Column(nullable = false, length = 10)
    private String status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected NotificationEmail() {}

    /** @param link a full address into the app, or null */
    public NotificationEmail(
            UUID id, UUID requestId, Recipient to, Notification.Message message, String link, Instant now) {
        this.id = id;
        this.requestId = requestId;
        this.userId = to.userId();
        this.kind = message.kind();
        this.toAddress = to.email();
        this.toName = to.name();
        this.subject = message.title();
        this.body = message.body() == null ? "" : message.body();
        this.link = link;
        this.status = PENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    public record Recipient(UUID userId, String email, String name) {}

    public void sent(Instant now) {
        status = SENT;
        attempts++;
        sentAt = now;
        lastError = null;
    }

    /** Tries again later, each time waiting twice as long (1, 2, 4 … minutes); FAILED after the last. */
    public void failed(String error, Instant now) {
        attempts++;
        lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
        if (attempts >= MAX_ATTEMPTS) {
            status = FAILED;
        } else {
            nextAttemptAt = now.plus(Duration.ofMinutes(1L << (attempts - 1)));
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getKind() {
        return kind;
    }

    public String getToAddress() {
        return toAddress;
    }

    public String getToName() {
        return toName;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public String getLink() {
        return link;
    }

    public String getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }
}
