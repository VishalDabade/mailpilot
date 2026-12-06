package com.mailpilot.common.security;

import java.util.Set;
import java.util.UUID;

/**
 * The caller, built only from a validated access token.
 *
 * @param permissionScopes scoped grants such as {@code campaign.send@WS:<id>} or
 *     {@code contact.view@TEAM}
 * @param workspaceIds workspaces the caller may use ({@code ws} claim)
 */
public record MailPilotPrincipal(
        UUID userId,
        UserType userType,
        UUID tenantId,
        String name,
        Set<String> roles,
        Set<String> permissions,
        Set<String> permissionScopes,
        Set<UUID> workspaceIds) {

    private static final String PLATFORM_PREFIX = "platform.";

    public MailPilotPrincipal {
        roles = Set.copyOf(roles);
        permissions = Set.copyOf(permissions);
        permissionScopes = Set.copyOf(permissionScopes);
        workspaceIds = Set.copyOf(workspaceIds);
    }

    /**
     * True when the caller holds the permission tenant-wide or in any scope. {@code platform.*}
     * permissions count only for platform users (reference rule).
     */
    public boolean hasPermission(String permission) {
        if (permission.startsWith(PLATFORM_PREFIX) && userType != UserType.PLATFORM) {
            return false;
        }
        if (permissions.contains(permission)) {
            return true;
        }
        String scopedPrefix = permission + "@";
        return permissionScopes.stream().anyMatch(s -> s.startsWith(scopedPrefix));
    }

    public boolean canUseWorkspace(UUID workspaceId) {
        return workspaceIds.contains(workspaceId);
    }
}
