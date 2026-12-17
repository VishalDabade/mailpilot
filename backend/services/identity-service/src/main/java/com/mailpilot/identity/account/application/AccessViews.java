package com.mailpilot.identity.account.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What the account APIs return (never entities). */
public final class AccessViews {

    private AccessViews() {}

    /** The signed-in admin calling an API: rules depend on who they are. */
    public record Caller(UUID userId, Set<String> roles) {

        public boolean isSuperAdmin() {
            return roles.contains(com.mailpilot.identity.account.domain.RoleTemplates.SUPER_ADMIN);
        }
    }

    public record RoleRef(UUID id, String code, String name) {}

    public record UserSummary(
            UUID id,
            String email,
            String name,
            String status,
            boolean locked,
            List<RoleRef> roles,
            Instant lastLoginAt,
            Instant createdAt) {}

    public record UserDetail(
            UUID id,
            String email,
            String name,
            String status,
            boolean locked,
            Instant lockedUntil,
            boolean mustChangePassword,
            List<RoleRef> roles,
            List<String> permissions,
            List<String> permissionScopes,
            Instant lastLoginAt,
            Instant passwordChangedAt,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    /**
     * An invited user and their new invitation link, for the admin to copy and share. The link is a
     * credential: it is shown only to this admin, never stored or logged.
     */
    public record Invited(UserDetail user, String invitationLink, Instant linkExpiresAt) {}

    public record RoleView(
            UUID id,
            String code,
            String name,
            String description,
            boolean systemRole,
            /* permission → ALL or OWN */
            Map<String, String> permissions,
            long userCount,
            long version) {}

    /**
     * @param ownScope whether it can be granted for the user's own records only
     * @param locked permissions of the access module cannot be switched off
     */
    public record PermissionView(
            String code,
            String module,
            String submodule,
            String action,
            String name,
            String description,
            boolean ownScope,
            String status,
            boolean locked,
            Instant updatedAt) {}

    /** A user's roles, exceptions and the access that results. */
    public record UserAccessView(
            UUID userId,
            long version,
            List<RoleRef> roles,
            List<OverrideView> overrides,
            /* permission → ALL or OWN, after roles, exceptions and switched-off permissions */
            Map<String, String> effective) {}

    public record OverrideView(
            String permission, String effect, String scope, UUID grantedBy, String grantedByName, Instant grantedAt) {}

    public record AccessEventView(
            UUID id,
            Instant occurredAt,
            UUID userId,
            String userName,
            String userEmail,
            String method,
            String path,
            String permission,
            String outcome,
            String ip) {}

    public record PermissionChangeView(
            UUID id,
            Instant occurredAt,
            UUID actorId,
            String actorName,
            String targetType,
            String targetId,
            String targetName,
            String permission,
            String change,
            String detail) {}

    /**
     * A sign-in session. {@code id} is a reference to it, not the session id itself, which would let
     * whoever sees it take over the session.
     */
    public record SessionView(
            String id,
            UUID userId,
            String userName,
            String userEmail,
            Instant signedInAt,
            Instant lastActiveAt,
            Instant expiresAt,
            String ip,
            String userAgent) {}

    /** {@code userName} and {@code userEmail} are filled in the organization-wide list only. */
    public record SignInView(
            UUID id,
            UUID userId,
            String userName,
            String userEmail,
            Instant occurredAt,
            String outcome,
            String ip,
            String userAgent) {}
}
