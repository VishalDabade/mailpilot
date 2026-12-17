package com.mailpilot.identity.account.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One refused API request (the access log). Never changed. */
@Entity
@Table(name = "access_event")
public class AccessEvent {

    public static final String DENIED = "DENIED";
    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "user_id", columnDefinition = "uuid", updatable = false)
    private UUID userId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(nullable = false, updatable = false, length = 10)
    private String method;

    @Column(nullable = false, updatable = false, length = 500)
    private String path;

    @Column(updatable = false, length = 300)
    private String permission;

    @Column(nullable = false, updatable = false, length = 20)
    private String outcome;

    @Column(updatable = false, length = 45)
    private String ip;

    protected AccessEvent() {}

    public AccessEvent(
            UUID userId, Instant occurredAt, String method, String path, String permission, String outcome, String ip) {
        this.id = UuidV7.generate();
        this.userId = userId;
        this.occurredAt = occurredAt;
        this.method = cut(method, 10);
        this.path = cut(path, 500);
        this.permission = cut(permission, 300);
        this.outcome = outcome;
        this.ip = cut(ip, 45);
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getMethod() {
        return method;
    }

    public String getPath() {
        return path;
    }

    public String getPermission() {
        return permission;
    }

    public String getOutcome() {
        return outcome;
    }

    public String getIp() {
        return ip;
    }
}
