package com.mailpilot.identity.account.domain;

import com.mailpilot.common.security.UserType;
import com.mailpilot.common.tenant.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * A person who signs in: a tenant user or a platform operator. Deliberately not tenant-filtered: login
 * must find the account by email before any tenant is known (reference note). Access goes through the
 * account services, which always check the tenant.
 */
@Entity
@Table(name = "user_account")
public class UserAccount extends AuditedEntity {

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "user_type", nullable = false, updatable = false)
    private UserType userType;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "email_normalized", nullable = false)
    private String emailNormalized;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "password_hash")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private UserStatus status;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "mfa_required", nullable = false)
    private boolean mfaRequired;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "locale", nullable = false)
    private String locale = "en";

    @Column(name = "time_zone", nullable = false)
    private String timeZone = "UTC";

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected UserAccount() {}

    private UserAccount(UUID tenantId, UserType userType, String email, String name, UserStatus status) {
        if ((userType == UserType.PLATFORM) != (tenantId == null)) {
            throw new IllegalArgumentException("Platform users have no tenant; tenant users must have one");
        }
        this.tenantId = tenantId;
        this.userType = userType;
        this.email = email.strip();
        this.emailNormalized = normalize(email);
        this.name = name.strip();
        this.status = status;
    }

    public static UserAccount platformUser(String email, String name) {
        return platformUser(email, name, UserStatus.ACTIVE);
    }

    public static UserAccount platformUser(String email, String name, UserStatus status) {
        return new UserAccount(null, UserType.PLATFORM, email, name, status);
    }

    public static UserAccount tenantUser(UUID tenantId, String email, String name, UserStatus status) {
        return new UserAccount(tenantId, UserType.TENANT, email, name, status);
    }

    public static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public void rename(String name) {
        this.name = name.strip();
    }

    /** Soft delete (a revoked invitation): frees the email for a new account. */
    public void markDeleted(Instant at) {
        this.deletedAt = at;
    }

    /** After a password reset: the person proved they own the email, so lockout no longer applies. */
    public void unlock() {
        this.failedAttempts = 0;
        this.lockedUntil = null;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public void markEmailVerified(Instant at) {
        this.emailVerifiedAt = at;
        if (status == UserStatus.PENDING_VERIFICATION || status == UserStatus.INVITED) {
            status = UserStatus.ACTIVE;
        }
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    /** Counts a failed password; locks the account when the limit is reached. Returns true if it locked now. */
    public boolean recordFailedAttempt(Instant now, int maxAttempts, java.time.Duration lockFor) {
        if (lockedUntil != null && !lockedUntil.isAfter(now)) {
            failedAttempts = 0;
            lockedUntil = null;
        }
        failedAttempts++;
        if (failedAttempts >= maxAttempts) {
            lockedUntil = now.plus(lockFor);
            return true;
        }
        return false;
    }

    public void recordSuccessfulLogin(Instant now) {
        failedAttempts = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public UserType getUserType() {
        return userType;
    }

    public String getEmail() {
        return email;
    }

    public String getName() {
        return name;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public UserStatus getStatus() {
        return status;
    }

    public void setStatus(UserStatus status) {
        this.status = status;
    }

    public int getFailedAttempts() {
        return failedAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public String getLocale() {
        return locale;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public boolean isMfaRequired() {
        return mfaRequired;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }
}
