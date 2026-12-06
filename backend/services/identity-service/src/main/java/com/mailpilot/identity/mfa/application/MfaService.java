package com.mailpilot.identity.mfa.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.UserType;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.config.IdentityProperties;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Two-step sign-in with an authenticator app (plan 9.1): the TOTP secret is stored encrypted, recovery
 * codes only as SHA-256 hashes, and a code is accepted once. Platform operators must use it; a company
 * can require it for everyone.
 */
@Service
public class MfaService {

    public static final String ISSUER = "MailPilot";
    /** Authority on a session that passed the second step; becomes {@code amr: [pwd, otp]} in tokens. */
    public static final String OTP_AUTHORITY = "AMR_OTP";

    public static final int RECOVERY_CODES = 10;
    private static final String TOTP = "TOTP";
    private static final String RECOVERY_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    public enum Check {
        CODE,
        RECOVERY_CODE,
        WRONG
    }

    public enum ChangedBy {
        SELF,
        ADMIN
    }

    /** {@code available}: false while the feature is switched off ({@code mailpilot.identity.mfa-enabled}). */
    public record Status(
            boolean available, boolean enabled, boolean required, Instant enabledAt, int recoveryCodesLeft) {}

    public record Enrollment(String secret, String otpauthUri, String qrCode) {}

    private record Credential(UUID id, String secret, Instant confirmedAt, Long lastUsedStep) {}

    private final UserAccountRepository accounts;
    private final EnvelopeEncryptor encryptor;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final boolean available;

    public MfaService(
            UserAccountRepository accounts,
            EnvelopeEncryptor encryptor,
            OutboxEventPublisher events,
            AuditRecorder audit,
            JdbcClient jdbc,
            Clock clock,
            IdentityProperties properties) {
        this.available = properties.mfaEnabled();
        this.accounts = accounts;
        this.encryptor = encryptor;
        this.events = events;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // ---- state ---------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        UserAccount account = account(userId);
        Optional<Credential> credential = credential(userId).filter(c -> c.confirmedAt() != null);
        int left = credential.isEmpty()
                ? 0
                : jdbc.sql("SELECT COUNT(*) FROM mfa_recovery_code WHERE user_id = ? AND used_at IS NULL")
                        .param(UuidBytes.toBytes(userId))
                        .query(Integer.class)
                        .single();
        return new Status(
                available,
                credential.isPresent(),
                isRequired(account),
                credential.map(Credential::confirmedAt).orElse(null),
                left);
    }

    /**
     * Whether two-step sign-in is switched on for the product. While off (until the project end, product
     * owner decision of 2026-12-06) nobody is asked for a code, nothing is required and setup is refused;
     * stored settings are kept and apply again once it is switched on.
     */
    public boolean available() {
        return available;
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(UUID userId) {
        return credential(userId).filter(c -> c.confirmedAt() != null).isPresent();
    }

    /** Platform operators always; tenant people when their account or their company requires it. */
    @Transactional(readOnly = true)
    public boolean isRequired(UserAccount account) {
        if (!available) {
            return false;
        }
        if (account.getUserType() == UserType.PLATFORM || account.isMfaRequired()) {
            return true;
        }
        return account.getTenantId() != null && companyRequiresMfa(account.getTenantId());
    }

    /** Ids among {@code userIds} that have two-step sign-in turned on. */
    @Transactional(readOnly = true)
    public Set<UUID> enabledAmong(Collection<UUID> userIds) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        List<byte[]> ids = userIds.stream().map(UuidBytes::toBytes).toList();
        return new HashSet<>(
                jdbc.sql("SELECT user_id FROM mfa_credential WHERE confirmed_at IS NOT NULL AND user_id IN (:ids)")
                        .param("ids", ids)
                        .query((rs, i) -> UuidBytes.fromBytes(rs.getBytes(1)))
                        .list());
    }

    // ---- setup ---------------------------------------------------------------------------------------

    /** Starts (or restarts) setup: a new secret replaces an unfinished one. */
    @Transactional
    public Enrollment startEnrollment(UUID userId) {
        requireAvailable();
        UserAccount account = account(userId);
        if (isEnabled(userId)) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION,
                    "Two-step sign-in is already on. Turn it off first to change phones.");
        }
        String secret = Totp.newSecret();
        jdbc.sql("DELETE FROM mfa_credential WHERE user_id = ? AND type = ?")
                .params(UuidBytes.toBytes(userId), TOTP)
                .update();
        jdbc.sql("INSERT INTO mfa_credential (id, user_id, type, secret_encrypted, created_at) VALUES (?, ?, ?, ?, ?)")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        UuidBytes.toBytes(userId),
                        TOTP,
                        encryptor.encrypt(secret, context(userId)),
                        Timestamp.from(clock.instant()))
                .update();
        String uri = Totp.otpauthUri(ISSUER, account.getEmail(), secret);
        return new Enrollment(secret, uri, QrCodes.pngDataUrl(uri));
    }

    /** Finishes setup with a code from the app; returns the new recovery codes (shown once). */
    @Transactional
    public List<String> confirmEnrollment(UUID userId, String code) {
        requireAvailable();
        Credential credential = credential(userId)
                .orElseThrow(() -> new BusinessRuleException(
                        ErrorCodes.INVALID_STATE_TRANSITION, "Start the setup again: scan a new QR code."));
        if (credential.confirmedAt() != null) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "Two-step sign-in is already on.");
        }
        if (!acceptTotp(credential, code)) {
            throw wrongCode();
        }
        jdbc.sql("UPDATE mfa_credential SET confirmed_at = ? WHERE id = ?")
                .params(Timestamp.from(clock.instant()), UuidBytes.toBytes(credential.id()))
                .update();
        List<String> codes = newRecoveryCodes(userId);
        audit.record("identity.mfa.enabled", "UserAccount", userId, Map.of("type", TOTP));
        events.publish(IdentityEvents.MFA_ENABLED, 1, "UserAccount", userId, Map.of("userId", userId.toString()));
        return codes;
    }

    // ---- use -----------------------------------------------------------------------------------------

    /** Checks a sign-in code: six digits from the app, or else a recovery code (each works once). */
    @Transactional
    public Check verify(UUID userId, String entered) {
        Optional<Credential> credential = credential(userId).filter(c -> c.confirmedAt() != null);
        if (credential.isEmpty() || entered == null || entered.isBlank()) {
            return Check.WRONG;
        }
        if (Totp.normalise(entered) != null) {
            return acceptTotp(credential.get(), entered) ? Check.CODE : Check.WRONG;
        }
        int used = jdbc.sql(
                        "UPDATE mfa_recovery_code SET used_at = ? WHERE user_id = ? AND code_hash = ? AND used_at IS NULL")
                .params(Timestamp.from(clock.instant()), UuidBytes.toBytes(userId), recoveryHash(entered))
                .update();
        if (used == 0) {
            return Check.WRONG;
        }
        audit.record("identity.mfa.recovery_code_used", "UserAccount", userId, Map.of());
        return Check.RECOVERY_CODE;
    }

    @Transactional
    public List<String> regenerateRecoveryCodes(UUID userId, String code) {
        requireAvailable();
        requireCurrentCode(userId, code);
        List<String> codes = newRecoveryCodes(userId);
        audit.record("identity.mfa.recovery_codes_regenerated", "UserAccount", userId, Map.of());
        return codes;
    }

    /** The person turns it off themselves, with a current code; not allowed when it is required. */
    @Transactional
    public void disable(UUID userId, String code) {
        if (isRequired(account(userId))) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION,
                    "Two-step sign-in is required for your account and cannot be turned off.");
        }
        requireCurrentCode(userId, code);
        remove(userId, ChangedBy.SELF);
    }

    /** An administrator resets it for someone who lost their phone; they set it up again at next sign-in if required. */
    @Transactional
    public void reset(UUID userId) {
        if (credential(userId).isEmpty()) {
            return;
        }
        remove(userId, ChangedBy.ADMIN);
    }

    // ---- company policy ------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public boolean companyRequiresMfa(UUID tenantId) {
        return jdbc.sql("SELECT mfa_required FROM security_policy WHERE tenant_id = ?")
                .param(UuidBytes.toBytes(tenantId))
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    @Transactional
    public void setCompanyRequiresMfa(UUID tenantId, boolean required, UUID changedBy) {
        requireAvailable();
        jdbc.sql(
                        """
                INSERT INTO security_policy (tenant_id, mfa_required, updated_at, updated_by) VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE mfa_required = VALUES(mfa_required), updated_at = VALUES(updated_at),
                    updated_by = VALUES(updated_by)""")
                .params(
                        UuidBytes.toBytes(tenantId),
                        required,
                        Timestamp.from(clock.instant()),
                        changedBy == null ? null : UuidBytes.toBytes(changedBy))
                .update();
        audit.record("identity.security_policy.updated", "SecurityPolicy", tenantId, Map.of("mfaRequired", required));
    }

    // ---- internals -----------------------------------------------------------------------------------

    private void requireAvailable() {
        if (!available) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION, "Two-step sign-in is not available yet.");
        }
    }

    private void requireCurrentCode(UUID userId, String code) {
        Credential credential = credential(userId)
                .filter(c -> c.confirmedAt() != null)
                .orElseThrow(() ->
                        new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "Two-step sign-in is off."));
        if (!acceptTotp(credential, code)) {
            throw wrongCode();
        }
    }

    private void remove(UUID userId, ChangedBy by) {
        jdbc.sql("DELETE FROM mfa_recovery_code WHERE user_id = ?")
                .param(UuidBytes.toBytes(userId))
                .update();
        jdbc.sql("DELETE FROM mfa_credential WHERE user_id = ?")
                .param(UuidBytes.toBytes(userId))
                .update();
        UserAccount account = account(userId);
        audit.record(
                by == ChangedBy.SELF ? "identity.mfa.disabled" : "identity.mfa.reset", "UserAccount", userId, Map.of());
        events.publish(
                IdentityEvents.MFA_DISABLED,
                1,
                "UserAccount",
                userId,
                Map.of(
                        "userId", userId.toString(),
                        "email", account.getEmail(),
                        "name", account.getName(),
                        "by", by.name()));
    }

    /** Accepts a TOTP code once: the step is recorded atomically so a replayed code fails. */
    private boolean acceptTotp(Credential credential, String code) {
        OptionalLong step = Totp.matchingStep(credential.secret(), code, clock.instant(), credential.lastUsedStep());
        if (step.isEmpty()) {
            return false;
        }
        int updated = jdbc.sql(
                        """
                UPDATE mfa_credential SET last_used_step = ?, last_used_at = ?
                WHERE id = ? AND (last_used_step IS NULL OR last_used_step < ?)""")
                .params(
                        step.getAsLong(),
                        Timestamp.from(clock.instant()),
                        UuidBytes.toBytes(credential.id()),
                        step.getAsLong())
                .update();
        return updated == 1;
    }

    private List<String> newRecoveryCodes(UUID userId) {
        jdbc.sql("DELETE FROM mfa_recovery_code WHERE user_id = ?")
                .param(UuidBytes.toBytes(userId))
                .update();
        List<String> codes = new ArrayList<>();
        Timestamp now = Timestamp.from(clock.instant());
        for (int i = 0; i < RECOVERY_CODES; i++) {
            String code = randomCode(5) + "-" + randomCode(5);
            codes.add(code);
            jdbc.sql("INSERT INTO mfa_recovery_code (id, user_id, code_hash, created_at) VALUES (?, ?, ?, ?)")
                    .params(UuidBytes.toBytes(UuidV7.next()), UuidBytes.toBytes(userId), recoveryHash(code), now)
                    .update();
        }
        return codes;
    }

    private static String randomCode(int length) {
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(RECOVERY_ALPHABET.charAt(RANDOM.nextInt(RECOVERY_ALPHABET.length())));
        }
        return out.toString();
    }

    static String recoveryHash(String code) {
        String normalised = code.toLowerCase().replaceAll("[^a-z0-9]", "");
        return Hashing.sha256Hex("mfa-recovery:" + normalised);
    }

    private Optional<Credential> credential(UUID userId) {
        return jdbc.sql(
                        "SELECT id, secret_encrypted, confirmed_at, last_used_step FROM mfa_credential WHERE user_id = ? AND type = ?")
                .params(UuidBytes.toBytes(userId), TOTP)
                .query((rs, i) -> new Credential(
                        UuidBytes.fromBytes(rs.getBytes(1)),
                        encryptor.decryptToString(rs.getString(2), context(userId)),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(),
                        rs.getObject(4) == null ? null : rs.getLong(4)))
                .optional();
    }

    private UserAccount account(UUID userId) {
        return accounts.findById(userId)
                .filter(a -> !a.isDeleted())
                .orElseThrow(() -> new BusinessRuleException(ErrorCodes.NOT_FOUND, "Unknown account."));
    }

    private static String context(UUID userId) {
        return "mfa:" + userId;
    }

    private static BadRequestException wrongCode() {
        return new BadRequestException(
                ErrorCodes.VALIDATION_FAILED, "That code is not correct. Use the current code from your app.");
    }
}
