package com.mailpilot.identity.account.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.hibernate.annotations.SQLRestriction;

/**
 * Someone who can sign in. The email is the login name and unique among accounts that are not
 * deleted (a cancelled invitation is soft-deleted and frees its address).
 */
@Entity
@Table(name = "user_account")
@SoftDeletable
@SQLRestriction("deleted_at IS NULL")
public class UserAccount extends AuditedEntity {

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 200)
    private String name;

    @Sensitive
    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private UserStatus status;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @NotAudited // sign-in bookkeeping: belongs to the sign-in history, not the audit trail
    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @NotAudited
    @Column(name = "locked_until")
    private Instant lockedUntil;

    @NotAudited
    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "user_role",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    /** Single-user exceptions to the roles: permission → GRANT or DENY. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_permission", joinColumns = @JoinColumn(name = "user_id"))
    @MapKeyColumn(name = "permission", length = 100)
    private Map<String, PermissionOverride> overrides = new HashMap<>();

    protected UserAccount() {}

    private UserAccount(String email, String name) {
        this.email = normalizeEmail(email);
        this.name = name;
        this.status = UserStatus.INVITED;
    }

    /** A new account waiting for its invitation to be accepted. */
    public static UserAccount invite(String email, String name, Collection<Role> roles) {
        UserAccount user = new UserAccount(email, name);
        user.replaceRoles(roles);
        return user;
    }

    /**
     * The first Super Admin, created from configuration at first start. Its password is known to
     * whoever wrote the configuration, so it must be changed at the first sign-in.
     */
    public static UserAccount firstAdmin(String email, String name, String encodedPassword, Role superAdmin) {
        UserAccount user = new UserAccount(email, name);
        user.roles.add(superAdmin);
        user.passwordHash = encodedPassword;
        user.status = UserStatus.ACTIVE;
        user.mustChangePassword = true;
        return user;
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /** Accepting the invitation: sets the (already hashed) first password and makes the account usable. */
    public void activateWithPassword(String encodedPassword, Instant now) {
        if (status != UserStatus.INVITED) {
            throw new IllegalStateException("Only invited users can set a first password");
        }
        this.passwordHash = encodedPassword;
        this.passwordChangedAt = now;
        this.status = UserStatus.ACTIVE;
        this.failedAttempts = 0;
        this.lockedUntil = null;
    }

    /**
     * A new (already hashed) password, chosen by the person: with the current password or with a
     * reset link. Ends a lockout, since they proved control of the account, and the forced change.
     */
    public void changePassword(String encodedPassword, Instant now) {
        if (status != UserStatus.ACTIVE) {
            throw new IllegalStateException("Only active users can change their password");
        }
        this.passwordHash = encodedPassword;
        this.passwordChangedAt = now;
        this.mustChangePassword = false;
        this.failedAttempts = 0;
        this.lockedUntil = null;
    }

    public void replaceRoles(Collection<Role> newRoles) {
        if (newRoles.isEmpty()) {
            throw new IllegalArgumentException("A user needs at least one role");
        }
        roles.clear();
        roles.addAll(newRoles);
    }

    public void rename(String newName) {
        this.name = newName;
    }

    /** Cannot sign in or get new tokens. */
    public void deactivate() {
        if (status == UserStatus.DISABLED) {
            throw new IllegalStateException("User is already deactivated");
        }
        status = UserStatus.DISABLED;
    }

    /** Back to ACTIVE if a password was set, otherwise back to INVITED (they still need a link). */
    public void reactivate() {
        if (status != UserStatus.DISABLED) {
            throw new IllegalStateException("Only deactivated users can be reactivated");
        }
        status = passwordHash == null ? UserStatus.INVITED : UserStatus.ACTIVE;
        failedAttempts = 0;
        lockedUntil = null;
    }

    /** An admin lifts a lockout before it expires. */
    public void unlock() {
        failedAttempts = 0;
        lockedUntil = null;
    }

    /** After {@code maxAttempts} wrong passwords in a row the account is locked for {@code lockFor}. */
    public void recordFailedLogin(int maxAttempts, Duration lockFor, Instant now) {
        if (isLocked(now)) {
            return;
        }
        failedAttempts++;
        if (failedAttempts >= maxAttempts) {
            lockedUntil = now.plus(lockFor);
            failedAttempts = 0;
        }
    }

    public void recordSuccessfulLogin(Instant now) {
        failedAttempts = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public boolean canLogIn() {
        return status == UserStatus.ACTIVE && passwordHash != null && !isDeleted();
    }

    public boolean hasRole(String code) {
        return roles.stream().anyMatch(r -> r.getCode().equals(code));
    }

    public Set<String> roleCodes() {
        Set<String> codes = new TreeSet<>();
        roles.forEach(r -> codes.add(r.getCode()));
        return codes;
    }

    /** What the user may do, with the permissions switched off for everyone removed. */
    public EffectiveAccess access(Set<String> inactivePermissions) {
        return EffectiveAccess.of(roles, overrides, inactivePermissions);
    }

    /** Permission → exception, sorted. */
    public Map<String, PermissionOverride> getOverrides() {
        return new TreeMap<>(overrides);
    }

    /** Sets the user's exceptions; one that did not change keeps who gave it and when. */
    public void replaceOverrides(Map<String, PermissionOverride> wanted) {
        overrides.keySet().retainAll(wanted.keySet());
        wanted.forEach((permission, o) -> {
            PermissionOverride current = overrides.get(permission);
            if (!o.sameAs(current)) {
                overrides.put(permission, o);
            }
        });
    }

    public Set<Role> getRoles() {
        return Set.copyOf(roles);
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

    public boolean isMustChangePassword() {
        return mustChangePassword;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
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
}
