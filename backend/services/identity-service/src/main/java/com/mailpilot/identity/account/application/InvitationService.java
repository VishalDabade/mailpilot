package com.mailpilot.identity.account.application;

import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.tenant.guard.SqlTenantGuard;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.config.IdentityProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Invitation tokens (reference pattern): random 32 bytes, SHA-256 stored, single use, 7 days. Accepting
 * sets the first password and activates the account. A new invitation revokes the person's older ones.
 */
@Service
public class InvitationService {

    public enum Status {
        VALID,
        ACCEPTED,
        EXPIRED,
        INVALID
    }

    /** What the accept page shows; {@code userId} only when VALID. */
    public record Lookup(Status status, UUID userId, UUID tenantId, String email, String name) {}

    public record Accepted(UUID userId, String email) {}

    private final UserAccountRepository accounts;
    private final OutboxEventPublisher events;
    private final PasswordEncoder passwords;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final IdentityProperties properties;

    public InvitationService(
            UserAccountRepository accounts,
            OutboxEventPublisher events,
            PasswordEncoder passwords,
            JdbcClient jdbc,
            PlatformTransactionManager txManager,
            Clock clock,
            IdentityProperties properties) {
        this.accounts = accounts;
        this.events = events;
        this.passwords = passwords;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * Issues a token for an INVITED person and asks for the email. Runs in the inviter's transaction;
     * the invitation belongs to the person's company (none for platform users).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void issue(UserAccount user, UUID inviterId, String inviterName) {
        UUID tenantId = user.getTenantId();
        if (tenantId != null && !tenantId.equals(TenantContext.tenantId().orElse(null))) {
            throw new IllegalStateException("Invitations are issued inside the person's own company");
        }
        Instant now = clock.instant();
        jdbc.sql(
                        "UPDATE user_invitation SET revoked_at = ? WHERE tenant_id <=> ? AND user_id = ? AND accepted_at IS NULL AND revoked_at IS NULL")
                .params(Timestamp.from(now), UuidBytes.toBytes(tenantId), UuidBytes.toBytes(user.getId()))
                .update();
        String token = Hashing.randomToken(32);
        Instant expires = now.plus(properties.invitationTtl());
        jdbc.sql(
                        """
                INSERT INTO user_invitation (id, tenant_id, user_id, token_hash, expires_at, invited_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        UuidBytes.toBytes(tenantId),
                        UuidBytes.toBytes(user.getId()),
                        Hashing.tokenHash(token),
                        Timestamp.from(expires),
                        inviterId == null ? null : UuidBytes.toBytes(inviterId),
                        Timestamp.from(now))
                .update();
        Map<String, Object> payload = new HashMap<>();
        payload.put("userId", user.getId().toString());
        payload.put("email", user.getEmail());
        payload.put("name", user.getName());
        payload.put("inviterName", inviterName);
        payload.put("acceptUrl", properties.issuer() + "/invite?token=" + token);
        payload.put("expiresAt", expires.toString());
        events.publish(IdentityEvents.USER_INVITED, 1, "UserAccount", user.getId(), payload);
    }

    /** Revokes open invitations of a person (in the caller's transaction; no company for platform users). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeOpen(UUID userId) {
        jdbc.sql(
                        "UPDATE user_invitation SET revoked_at = ? WHERE tenant_id <=> ? AND user_id = ? AND accepted_at IS NULL AND revoked_at IS NULL")
                .params(
                        Timestamp.from(clock.instant()),
                        UuidBytes.toBytes(TenantContext.tenantId().orElse(null)),
                        UuidBytes.toBytes(userId))
                .update();
    }

    /** When the person's latest invitation was sent (for the users list). */
    @Transactional(readOnly = true)
    public Optional<Instant> lastSent(UUID userId) {
        return jdbc.sql("SELECT MAX(created_at) FROM user_invitation WHERE tenant_id <=> ? AND user_id = ?")
                .params(UuidBytes.toBytes(TenantContext.tenantId().orElse(null)), UuidBytes.toBytes(userId))
                .query((rs, i) -> rs.getTimestamp(1))
                .optional()
                .filter(java.util.Objects::nonNull)
                .map(Timestamp::toInstant);
    }

    /** Public page: what the token is for. No tenant context: looked up by token hash across companies. */
    public Lookup lookup(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return new Lookup(Status.INVALID, null, null, null, null);
        }
        record Row(UUID tenantId, UUID userId, Instant expires, Instant accepted, Instant revoked) {}
        Optional<Row> row;
        // Looked up by the token hash across companies: the person has no tenant context yet.
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("invitation lookup by token hash")) {
            row = jdbc.sql(
                            "SELECT tenant_id, user_id, expires_at, accepted_at, revoked_at FROM user_invitation WHERE token_hash = ?")
                    .param(Hashing.tokenHash(token))
                    .query((rs, i) -> new Row(
                            rs.getBytes(1) == null ? null : UuidBytes.fromBytes(rs.getBytes(1)),
                            UuidBytes.fromBytes(rs.getBytes(2)),
                            rs.getTimestamp(3).toInstant(),
                            rs.getTimestamp(4) == null
                                    ? null
                                    : rs.getTimestamp(4).toInstant(),
                            rs.getTimestamp(5) == null
                                    ? null
                                    : rs.getTimestamp(5).toInstant()))
                    .optional();
        }
        if (row.isEmpty() || row.get().revoked() != null) {
            return new Lookup(Status.INVALID, null, null, null, null);
        }
        Optional<UserAccount> user = accounts.findById(row.get().userId()).filter(u -> !u.isDeleted());
        if (user.isEmpty()) {
            return new Lookup(Status.INVALID, null, null, null, null);
        }
        if (row.get().accepted() != null || user.get().getStatus() != UserStatus.INVITED) {
            return new Lookup(
                    Status.ACCEPTED,
                    null,
                    null,
                    user.get().getEmail(),
                    user.get().getName());
        }
        if (!row.get().expires().isAfter(clock.instant())) {
            return new Lookup(
                    Status.EXPIRED,
                    null,
                    null,
                    user.get().getEmail(),
                    user.get().getName());
        }
        return new Lookup(
                Status.VALID,
                user.get().getId(),
                row.get().tenantId(),
                user.get().getEmail(),
                user.get().getName());
    }

    /** Field → message on a policy problem; empty map and an {@link Accepted} result on success. */
    public record AcceptResult(Map<String, String> errors, Accepted accepted, Status status) {}

    public AcceptResult accept(String token, String name, String password) {
        Lookup found = lookup(token);
        if (found.status() != Status.VALID) {
            return new AcceptResult(Map.of(), null, found.status());
        }
        Map<String, String> errors = new java.util.LinkedHashMap<>();
        if (name == null || name.isBlank()) {
            errors.put("name", "Enter your name.");
        } else if (name.strip().length() > 120) {
            errors.put("name", "Use at most 120 characters.");
        }
        List<String> problems = PasswordPolicy.violations(password, found.email(), name);
        if (!problems.isEmpty()) {
            errors.put("password", String.join(" ", problems));
        }
        if (!errors.isEmpty()) {
            return new AcceptResult(errors, null, Status.VALID);
        }
        try (TenantContext.Scope ignored = TenantContext.bind(found.tenantId(), null, found.userId())) {
            tx.executeWithoutResult(s -> {
                Instant now = clock.instant();
                int marked = jdbc.sql(
                                "UPDATE user_invitation SET accepted_at = ? WHERE tenant_id <=> ? AND token_hash = ? AND accepted_at IS NULL AND revoked_at IS NULL")
                        .params(Timestamp.from(now), UuidBytes.toBytes(found.tenantId()), Hashing.tokenHash(token))
                        .update();
                if (marked != 1) {
                    throw new IllegalStateException("Invitation already used");
                }
                UserAccount user = accounts.findById(found.userId()).orElseThrow();
                user.rename(name);
                user.setPasswordHash(passwords.encode(password));
                user.markEmailVerified(now); // INVITED → ACTIVE: the email link proves the address
            });
        }
        return new AcceptResult(Map.of(), new Accepted(found.userId(), found.email()), Status.ACCEPTED);
    }
}
