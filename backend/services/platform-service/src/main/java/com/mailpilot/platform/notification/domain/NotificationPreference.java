package com.mailpilot.platform.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** A person's choice for one kind of notification; kinds without one use the catalog's defaults. */
@Entity
@Table(name = "notification_preference")
public class NotificationPreference {

    @Embeddable
    public record Key(
            @Column(name = "user_id", columnDefinition = "uuid") UUID userId,
            @Column(name = "kind", length = 60) String kind)
            implements Serializable {}

    @EmbeddedId
    private Key key;

    @Column(name = "in_app", nullable = false)
    private boolean inApp;

    @Column(nullable = false)
    private boolean email;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected NotificationPreference() {}

    public NotificationPreference(UUID userId, String kind) {
        this.key = new Key(userId, kind);
    }

    public void choose(boolean inApp, boolean email, Instant now) {
        this.inApp = inApp;
        this.email = email;
        this.updatedAt = now;
    }

    public String getKind() {
        return key.kind();
    }

    public boolean isInApp() {
        return inApp;
    }

    public boolean isEmail() {
        return email;
    }
}
