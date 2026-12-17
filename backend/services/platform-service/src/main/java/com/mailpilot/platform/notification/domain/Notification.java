package com.mailpilot.platform.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One in-app notification for one person. */
@Entity
@Table(name = "notification")
public class Notification {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "request_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID requestId;

    @Column(nullable = false, length = 60, updatable = false)
    private String kind;

    @Column(nullable = false, length = 20, updatable = false)
    private String category;

    @Column(nullable = false, length = 300, updatable = false)
    private String title;

    @Column(length = 2000, updatable = false)
    private String body;

    @Column(length = 500, updatable = false)
    private String link;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "read_at")
    private Instant readAt;

    protected Notification() {}

    public Notification(UUID id, UUID userId, UUID requestId, Message message, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.requestId = requestId;
        this.kind = message.kind();
        this.category = message.category();
        this.title = message.title();
        this.body = message.body();
        this.link = message.link();
        this.createdAt = createdAt;
    }

    /** What a notification says, as written for its recipient. */
    public record Message(String kind, String category, String title, String body, String link) {}

    public void markRead(Instant now) {
        if (readAt == null) {
            readAt = now;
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

    public String getCategory() {
        return category;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public String getLink() {
        return link;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getReadAt() {
        return readAt;
    }
}
