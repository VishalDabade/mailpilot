package com.mailpilot.identity.account.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A one-time link for an INVITED user to set their first password. Only the token's hash is stored;
 * the token itself exists only in the link that was sent.
 */
@Entity
@Table(name = "user_invitation")
public class UserInvitation extends AuditedEntity {

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID userId;

    @Sensitive
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "token_hash", length = 64, nullable = false, updatable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @NotAudited // bookkeeping: the inviter was told it ran out (F-06)
    @Column(name = "expiry_notified_at")
    private Instant expiryNotifiedAt;

    protected UserInvitation() {}

    public UserInvitation(UUID userId, String tokenHash, Instant expiresAt) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    /** Usable exactly once, before it expires, unless a newer invitation replaced it. */
    public boolean isUsable(Instant now) {
        return acceptedAt == null && revokedAt == null && now.isBefore(expiresAt);
    }

    public void accept(Instant now) {
        if (!isUsable(now)) {
            throw new IllegalStateException("Invitation is no longer usable");
        }
        this.acceptedAt = now;
    }

    public void revoke(Instant now) {
        if (acceptedAt == null && revokedAt == null) {
            this.revokedAt = now;
        }
    }

    /** Marks that the inviter was told this invitation ran out unused. */
    public void expiryNotified(Instant now) {
        this.expiryNotifiedAt = now;
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
