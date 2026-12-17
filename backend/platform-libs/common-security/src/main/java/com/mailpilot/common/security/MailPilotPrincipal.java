package com.mailpilot.common.security;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The authenticated caller, built from a validated access token.
 *
 * <p>Token claims (issued by identity-service): {@code sub} user id (UUID), {@code name}, {@code email},
 * {@code roles}, {@code perms} (permission codes, see docs/permission-catalog.md), {@code perm_scopes}
 * (optional {@code "permission@OWN"} entries for permissions limited to the records the user created; a
 * permission without entries applies to every record).
 */
public record MailPilotPrincipal(
        UUID userId,
        String name,
        String email,
        Set<String> roles,
        Set<String> permissions,
        Map<String, Set<String>> permissionScopes) {

    /** Every record. */
    public static final String SCOPE_ALL = "ALL";

    /** Only records the user created ({@code created_by}). */
    public static final String SCOPE_OWN = "OWN";

    public MailPilotPrincipal {
        roles = Set.copyOf(roles);
        permissions = Set.copyOf(permissions);
        Map<String, Set<String>> copy = new HashMap<>();
        (permissionScopes == null ? Map.<String, Set<String>>of() : permissionScopes)
                .forEach((p, s) -> copy.put(p, Set.copyOf(s)));
        permissionScopes = Map.copyOf(copy);
    }

    /** Without scopes: every permission applies to every record. */
    public MailPilotPrincipal(UUID userId, String name, String email, Set<String> roles, Set<String> permissions) {
        this(userId, name, email, roles, permissions, Map.of());
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }

    /**
     * The scopes in which the caller holds {@code permission}: empty without the permission, {@code [ALL]}
     * when it is not limited, {@code [OWN]} when it covers only the caller's own records.
     */
    public Set<String> scopesOf(String permission) {
        if (!hasPermission(permission)) {
            return Set.of();
        }
        Set<String> limited = permissionScopes.get(permission);
        return limited == null || limited.isEmpty() || limited.contains(SCOPE_ALL) ? Set.of(SCOPE_ALL) : limited;
    }

    /** Whether {@code permission} reaches only the caller's own records, so queries must filter by creator. */
    public boolean ownRecordsOnly(String permission) {
        return scopesOf(permission).equals(Set.of(SCOPE_OWN));
    }
}
