package com.mailpilot.identity.session.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.MailPilotAuthentication;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.config.IdentityProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where each person is signed in (module 3.3). A row per identity-service browser session: created on
 * the first request after sign-in, touched as the app renews its tokens, ended by sign-out, timeout,
 * "sign out other sessions", a password reset or deactivation. An ended session is refused on its next
 * request and can no longer obtain tokens; access tokens it already holds expire within minutes.
 */
@Service
public class SessionRegistry {

    public static final String SIGNED_OUT = "SIGNED_OUT";
    public static final String REVOKED = "REVOKED";
    public static final String PASSWORD_RESET = "PASSWORD_RESET";
    public static final String DEACTIVATED = "DEACTIVATED";

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration idleTimeout;
    private final AuditRecorder audit;
    private final OutboxEventPublisher events;
    private final IdentityProperties properties;

    public SessionRegistry(
            JdbcClient jdbc,
            Clock clock,
            AuditRecorder audit,
            OutboxEventPublisher events,
            IdentityProperties properties,
            @Value("${server.servlet.session.timeout:30m}") Duration idleTimeout) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
        this.properties = properties;
        this.idleTimeout = idleTimeout;
    }

    public record SessionView(
            UUID id, String ip, String userAgent, Instant signedInAt, Instant lastSeenAt, boolean current) {}

    // ---- called by the session filter and the token customizer ---------------------------------------

    /**
     * Records a new signed-in session; the same login key again returns the existing row. A sign-in from a
     * browser and a network address never seen on the account before is a possible intruder: it is
     * audited and the person gets a security email (the first sign-in ever is not flagged).
     */
    @Transactional
    public UUID register(UUID userId, String loginKey, String ip, String userAgent) {
        String hash = keyHash(userId, loginKey);
        Optional<UUID> existing = idForKey(hash);
        if (existing.isPresent()) {
            return existing.get();
        }
        UUID id = UuidV7.next();
        Timestamp now = Timestamp.from(clock.instant());
        boolean unfamiliar = isUnfamiliar(userId, cut(ip, 45), cut(userAgent, 300));
        int inserted = jdbc.sql(
                        """
                INSERT IGNORE INTO user_session (id, user_id, login_key_hash, ip, user_agent, created_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(id),
                        UuidBytes.toBytes(userId),
                        hash,
                        cut(ip, 45),
                        cut(userAgent, 300),
                        now,
                        now)
                .update();
        if (inserted == 1 && unfamiliar) {
            flagNewDevice(userId, id, cut(ip, 45), userAgent, now.toInstant());
        }
        return idForKey(hash).orElse(id);
    }

    /** True when the account has signed in before, but never from this browser nor from this address. */
    private boolean isUnfamiliar(UUID userId, String ip, String userAgent) {
        return jdbc.sql(
                        """
                SELECT COUNT(*) > 0 AND SUM(CASE WHEN user_agent <=> ? OR ip <=> ? THEN 1 ELSE 0 END) = 0
                FROM user_session WHERE user_id = ?""")
                .params(userAgent, ip, UuidBytes.toBytes(userId))
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    private void flagNewDevice(UUID userId, UUID sessionId, String ip, String userAgent, Instant at) {
        record Person(UUID tenantId, String type, String email, String name) {}
        Optional<Person> person = jdbc.sql(
                        "SELECT tenant_id, user_type, email, name FROM user_account WHERE id = ? AND deleted_at IS NULL")
                .param(UuidBytes.toBytes(userId))
                .query((rs, i) -> new Person(
                        rs.getBytes(1) == null ? null : UuidBytes.fromBytes(rs.getBytes(1)),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4)))
                .optional();
        if (person.isEmpty()) {
            return;
        }
        Person p = person.get();
        String device = DeviceNames.of(userAgent);
        try (TenantContext.Scope ignored = TenantContext.bind(p.tenantId(), null, userId)) {
            audit.record("identity.session.new_device", "UserSession", sessionId, Map.of("device", device));
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("userId", userId.toString());
            payload.put("email", p.email());
            payload.put("name", p.name());
            payload.put("device", device);
            payload.put("ip", ip == null ? "unknown" : ip);
            payload.put("signedInAt", at.toString());
            payload.put(
                    "sessionsUrl", properties.webOrigin() + ("PLATFORM".equals(p.type()) ? "/platform" : "/account"));
            events.publish(IdentityEvents.NEW_DEVICE_SIGN_IN, 1, "UserAccount", userId, payload);
        }
    }

    /** The person's session a sign-in belongs to, if it is still open. */
    @Transactional(readOnly = true)
    public Optional<UUID> openSessionFor(UUID userId, String loginKey) {
        return jdbc.sql("SELECT id FROM user_session WHERE login_key_hash = ? AND user_id = ? AND ended_at IS NULL")
                .params(keyHash(userId, loginKey), UuidBytes.toBytes(userId))
                .query((rs, i) -> UuidBytes.fromBytes(rs.getBytes(1)))
                .optional();
    }

    @Transactional(readOnly = true)
    public boolean isEnded(UUID id) {
        return jdbc.sql("SELECT ended_at IS NOT NULL FROM user_session WHERE id = ?")
                .param(UuidBytes.toBytes(id))
                .query(Boolean.class)
                .optional()
                .orElse(true);
    }

    @Transactional
    public void touch(UUID id, String ip) {
        jdbc.sql("UPDATE user_session SET last_seen_at = ?, ip = COALESCE(?, ip) WHERE id = ? AND ended_at IS NULL")
                .params(Timestamp.from(clock.instant()), cut(ip, 45), UuidBytes.toBytes(id))
                .update();
    }

    /** The servlet session went away (sign-out or idle timeout). */
    @Transactional
    public void closed(UUID id, String reason) {
        jdbc.sql("UPDATE user_session SET ended_at = ?, end_reason = ? WHERE id = ? AND ended_at IS NULL")
                .params(Timestamp.from(clock.instant()), reason, UuidBytes.toBytes(id))
                .update();
    }

    // ---- the person's own sessions -------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<SessionView> mine(UUID userId, UUID currentId) {
        Instant activeSince = clock.instant().minus(idleTimeout);
        return jdbc.sql(
                        """
                SELECT id, ip, user_agent, created_at, last_seen_at FROM user_session
                WHERE user_id = ? AND ended_at IS NULL AND last_seen_at > ?
                ORDER BY last_seen_at DESC""")
                .params(UuidBytes.toBytes(userId), Timestamp.from(activeSince))
                .query((rs, i) -> {
                    UUID id = UuidBytes.fromBytes(rs.getBytes(1));
                    return new SessionView(
                            id,
                            rs.getString(2),
                            rs.getString(3),
                            rs.getTimestamp(4).toInstant(),
                            rs.getTimestamp(5).toInstant(),
                            id.equals(currentId));
                })
                .list();
    }

    /** Signs out one of the person's sessions. */
    @Transactional
    public void endMine(UUID userId, UUID sessionId) {
        int rows = jdbc.sql(
                        "UPDATE user_session SET ended_at = ?, end_reason = ? WHERE id = ? AND user_id = ? AND ended_at IS NULL")
                .params(
                        Timestamp.from(clock.instant()),
                        REVOKED,
                        UuidBytes.toBytes(sessionId),
                        UuidBytes.toBytes(userId))
                .update();
        if (rows == 0) {
            throw new NotFoundException("Session not found.");
        }
        audit.record("identity.session.ended", "UserSession", sessionId, Map.of("sessions", 1));
    }

    /** Signs out every session of the person except {@code keep} (the one asking). */
    @Transactional
    public int endOthers(UUID userId, UUID keep) {
        int rows = jdbc.sql(
                        """
                UPDATE user_session SET ended_at = ?, end_reason = ?
                WHERE user_id = ? AND ended_at IS NULL AND id <> ?""")
                .params(
                        Timestamp.from(clock.instant()),
                        REVOKED,
                        UuidBytes.toBytes(userId),
                        UuidBytes.toBytes(keep == null ? new UUID(0, 0) : keep))
                .update();
        if (rows > 0) {
            audit.record("identity.session.ended_others", "UserAccount", userId, Map.of("sessions", rows));
        }
        return rows;
    }

    /** After a password reset or deactivation: every session of the person ends. */
    @Transactional
    public int endAll(UUID userId, String reason) {
        return jdbc.sql("UPDATE user_session SET ended_at = ?, end_reason = ? WHERE user_id = ? AND ended_at IS NULL")
                .params(Timestamp.from(clock.instant()), reason, UuidBytes.toBytes(userId))
                .update();
    }

    /** The current request's own session (the {@code sid} claim of its access token). */
    public static Optional<UUID> currentSessionId() {
        Object sid = SecurityContextHolder.getContext().getAuthentication() instanceof MailPilotAuthentication a
                ? a.jwt().getClaims().get("sid")
                : null;
        try {
            return sid == null ? Optional.empty() : Optional.of(UUID.fromString(sid.toString()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private Optional<UUID> idForKey(String hash) {
        return jdbc.sql("SELECT id FROM user_session WHERE login_key_hash = ?")
                .param(hash)
                .query((rs, i) -> UuidBytes.fromBytes(rs.getBytes(1)))
                .optional();
    }

    /** Per person: a key (a servlet session id) can never point at someone else's session. */
    private static String keyHash(UUID userId, String loginKey) {
        return Hashing.sha256Hex(userId + ":" + loginKey);
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
