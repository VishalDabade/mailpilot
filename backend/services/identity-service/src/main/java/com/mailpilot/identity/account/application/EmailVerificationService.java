package com.mailpilot.identity.account.application;

import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.config.IdentityProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Email verification tokens (plan 3.1, reference token pattern): 32 random bytes, only the SHA-256
 * stored, single use, expiring. A new token revokes the person's older ones.
 */
@Service
public class EmailVerificationService {

    public enum Outcome {
        VERIFIED,
        ALREADY_VERIFIED,
        INVALID,
        EXPIRED
    }

    /** How many verification emails one person can ask for per hour. */
    static final int MAX_PER_HOUR = 3;

    private final UserAccountRepository accounts;
    private final OutboxEventPublisher events;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration ttl;
    private final String verifyBaseUrl;

    public EmailVerificationService(
            UserAccountRepository accounts,
            OutboxEventPublisher events,
            JdbcClient jdbc,
            Clock clock,
            IdentityProperties properties) {
        this.accounts = accounts;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
        this.ttl = properties.emailVerificationTtl();
        this.verifyBaseUrl = properties.issuer() + "/verify-email?token=";
    }

    /** Creates a token and asks notification-service to email the link. Joins the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void issue(UserAccount user) {
        Instant now = clock.instant();
        jdbc.sql(
                        "UPDATE email_verification SET revoked_at = ? WHERE user_id = ? AND used_at IS NULL AND revoked_at IS NULL")
                .params(Timestamp.from(now), UuidBytes.toBytes(user.getId()))
                .update();
        String token = Hashing.randomToken(32);
        Instant expires = now.plus(ttl);
        jdbc.sql(
                        "INSERT INTO email_verification (id, user_id, token_hash, expires_at, created_at) VALUES (?, ?, ?, ?, ?)")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        UuidBytes.toBytes(user.getId()),
                        Hashing.tokenHash(token),
                        Timestamp.from(expires),
                        Timestamp.from(now))
                .update();
        Map<String, Object> payload = new HashMap<>();
        payload.put("userId", user.getId().toString());
        payload.put("email", user.getEmail());
        payload.put("name", user.getName());
        payload.put("verifyUrl", verifyBaseUrl + token);
        payload.put("expiresAt", expires.toString());
        payload.put("locale", user.getLocale());
        events.publish(IdentityEvents.EMAIL_VERIFICATION_REQUESTED, 1, "UserAccount", user.getId(), payload);
    }

    /** Sends a fresh link to an account still waiting for verification; silently does nothing otherwise. */
    @Transactional
    public void resend(String email) {
        Optional<UserAccount> user = accounts.findActiveByEmail(UserAccount.normalize(email))
                .filter(u -> u.getStatus() == UserStatus.PENDING_VERIFICATION);
        if (user.isEmpty()) {
            return;
        }
        long recent = jdbc.sql("SELECT COUNT(*) FROM email_verification WHERE user_id = ? AND created_at > ?")
                .params(
                        UuidBytes.toBytes(user.get().getId()),
                        Timestamp.from(clock.instant().minus(Duration.ofHours(1))))
                .query(Long.class)
                .single();
        if (recent < MAX_PER_HOUR) {
            issue(user.get());
        }
    }

    @Transactional
    public Outcome verify(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Outcome.INVALID;
        }
        record Row(UUID id, UUID userId, Instant expiresAt, Instant usedAt, Instant revokedAt) {}
        Optional<Row> found = jdbc.sql(
                        "SELECT id, user_id, expires_at, used_at, revoked_at FROM email_verification WHERE token_hash = ? FOR UPDATE")
                .param(Hashing.tokenHash(token))
                .query((rs, i) -> new Row(
                        UuidBytes.fromBytes(rs.getBytes(1)),
                        UuidBytes.fromBytes(rs.getBytes(2)),
                        rs.getTimestamp(3).toInstant(),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant(),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()))
                .optional();
        if (found.isEmpty()) {
            return Outcome.INVALID;
        }
        Row row = found.get();
        UserAccount user =
                accounts.findById(row.userId()).filter(u -> !u.isDeleted()).orElse(null);
        if (user == null) {
            return Outcome.INVALID;
        }
        if (row.usedAt() != null || user.getStatus() == UserStatus.ACTIVE) {
            return Outcome.ALREADY_VERIFIED;
        }
        if (row.revokedAt() != null) {
            return Outcome.INVALID;
        }
        Instant now = clock.instant();
        if (!row.expiresAt().isAfter(now)) {
            return Outcome.EXPIRED;
        }
        jdbc.sql("UPDATE email_verification SET used_at = ? WHERE id = ?")
                .params(Timestamp.from(now), UuidBytes.toBytes(row.id()))
                .update();
        user.markEmailVerified(now);
        return Outcome.VERIFIED;
    }
}
