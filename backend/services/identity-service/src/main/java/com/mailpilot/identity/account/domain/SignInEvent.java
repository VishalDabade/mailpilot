package com.mailpilot.identity.account.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One attempt to sign in to a known account, or a sign-out. Never changed; not part of the audit trail. */
@Entity
@Table(name = "sign_in_event")
public class SignInEvent {

    public enum Outcome {
        SUCCESS,
        WRONG_PASSWORD,
        LOCKED,
        DISABLED,
        /** Signed out of MailPilot (the sign-in session ended). */
        SIGN_OUT;

        /** Failed attempts. */
        public static final java.util.Set<Outcome> FAILURES = java.util.EnumSet.of(WRONG_PASSWORD, LOCKED, DISABLED);
    }

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, length = 20)
    private Outcome outcome;

    @Column(name = "ip", updatable = false, length = 45)
    private String ip;

    @Column(name = "user_agent", updatable = false, length = 300)
    private String userAgent;

    protected SignInEvent() {}

    public SignInEvent(UUID userId, Outcome outcome, String ip, String userAgent, Instant now) {
        this.id = UuidV7.generate();
        this.userId = userId;
        this.outcome = outcome;
        this.ip = cut(ip, 45);
        this.userAgent = cut(userAgent, 300);
        this.occurredAt = now;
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

    public Outcome getOutcome() {
        return outcome;
    }

    public String getIp() {
        return ip;
    }

    public String getUserAgent() {
        return userAgent;
    }
}
