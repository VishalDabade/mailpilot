package com.mailpilot.identity.account.application;

import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.config.IdentityProperties;
import com.mailpilot.identity.session.application.SessionRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Forgot / reset password (reference flow): the answer never reveals whether an email has an account;
 * tokens are single use, one hour, SHA-256 stored, at most 3 per hour; a reset also lifts a lockout.
 */
@Service
public class PasswordResetService {

    public enum Status {
        VALID,
        USED,
        EXPIRED,
        INVALID
    }

    static final int MAX_PER_HOUR = 3;
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    private final UserAccountRepository accounts;
    private final OutboxEventPublisher events;
    private final PasswordEncoder passwords;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final IdentityProperties properties;
    private final SessionRegistry sessions;

    public PasswordResetService(
            UserAccountRepository accounts,
            OutboxEventPublisher events,
            PasswordEncoder passwords,
            JdbcClient jdbc,
            Clock clock,
            IdentityProperties properties,
            SessionRegistry sessions) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.events = events;
        this.passwords = passwords;
        this.jdbc = jdbc;
        this.clock = clock;
        this.properties = properties;
    }

    /** Emails a reset link to an active account with this email; silently does nothing otherwise. */
    @Transactional
    public void request(String email) {
        Optional<UserAccount> user = accounts.findActiveByEmail(UserAccount.normalize(email))
                .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getPasswordHash() != null);
        if (user.isEmpty()) {
            return;
        }
        UserAccount u = user.get();
        Instant now = clock.instant();
        long recent = jdbc.sql("SELECT COUNT(*) FROM password_reset WHERE user_id = ? AND created_at > ?")
                .params(UuidBytes.toBytes(u.getId()), Timestamp.from(now.minus(Duration.ofHours(1))))
                .query(Long.class)
                .single();
        if (recent >= MAX_PER_HOUR) {
            log.info("Password reset limit reached for user {}", u.getId());
            return;
        }
        jdbc.sql(
                        "UPDATE password_reset SET revoked_at = ? WHERE user_id = ? AND used_at IS NULL AND revoked_at IS NULL")
                .params(Timestamp.from(now), UuidBytes.toBytes(u.getId()))
                .update();
        String token = Hashing.randomToken(32);
        Instant expires = now.plus(properties.passwordResetTtl());
        jdbc.sql("INSERT INTO password_reset (id, user_id, token_hash, expires_at, created_at) VALUES (?, ?, ?, ?, ?)")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        UuidBytes.toBytes(u.getId()),
                        Hashing.tokenHash(token),
                        Timestamp.from(expires),
                        Timestamp.from(now))
                .update();
        Map<String, Object> payload = new HashMap<>();
        payload.put("userId", u.getId().toString());
        payload.put("email", u.getEmail());
        payload.put("name", u.getName());
        payload.put("resetUrl", properties.issuer() + "/reset-password?token=" + token);
        payload.put("expiresAt", expires.toString());
        events.publish(IdentityEvents.PASSWORD_RESET_REQUESTED, 1, "UserAccount", u.getId(), payload);
    }

    private record Row(UUID id, UUID userId, Instant expires, Instant used, Instant revoked) {}

    private Optional<Row> find(String token, boolean lock) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT id, user_id, expires_at, used_at, revoked_at FROM password_reset WHERE token_hash = ?"
                        + (lock ? " FOR UPDATE" : ""))
                .param(Hashing.tokenHash(token))
                .query((rs, i) -> new Row(
                        UuidBytes.fromBytes(rs.getBytes(1)),
                        UuidBytes.fromBytes(rs.getBytes(2)),
                        rs.getTimestamp(3).toInstant(),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant(),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()))
                .optional();
    }

    private Status status(Optional<Row> row) {
        if (row.isEmpty() || row.get().revoked() != null) {
            return Status.INVALID;
        }
        if (row.get().used() != null) {
            return Status.USED;
        }
        return row.get().expires().isAfter(clock.instant()) ? Status.VALID : Status.EXPIRED;
    }

    @Transactional(readOnly = true)
    public Status check(String token) {
        return status(find(token, false));
    }

    public record ResetResult(Status status, Map<String, String> errors) {}

    @Transactional
    public ResetResult reset(String token, String password) {
        Optional<Row> row = find(token, true);
        Status status = status(row);
        if (status != Status.VALID) {
            return new ResetResult(status, Map.of());
        }
        UserAccount user = accounts.findById(row.get().userId())
                .filter(u -> !u.isDeleted() && u.getStatus() == UserStatus.ACTIVE)
                .orElse(null);
        if (user == null) {
            return new ResetResult(Status.INVALID, Map.of());
        }
        List<String> problems = PasswordPolicy.violations(password, user.getEmail(), user.getName());
        if (!problems.isEmpty()) {
            return new ResetResult(Status.VALID, Map.of("password", String.join(" ", problems)));
        }
        Instant now = clock.instant();
        jdbc.sql("UPDATE password_reset SET used_at = ? WHERE id = ?")
                .params(Timestamp.from(now), UuidBytes.toBytes(row.get().id()))
                .update();
        jdbc.sql(
                        "UPDATE password_reset SET revoked_at = ? WHERE user_id = ? AND used_at IS NULL AND revoked_at IS NULL")
                .params(Timestamp.from(now), UuidBytes.toBytes(user.getId()))
                .update();
        user.setPasswordHash(passwords.encode(password));
        user.unlock();
        // Whoever knew the old password is signed out everywhere.
        sessions.endAll(user.getId(), SessionRegistry.PASSWORD_RESET);
        return new ResetResult(Status.USED, Map.of());
    }
}
