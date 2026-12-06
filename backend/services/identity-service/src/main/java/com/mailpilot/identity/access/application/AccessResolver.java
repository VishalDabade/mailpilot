package com.mailpilot.identity.access.application;

import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.identity.access.domain.PermissionScope;
import com.mailpilot.identity.access.domain.RoleAssignment;
import com.mailpilot.identity.access.domain.RoleAssignmentRepository;
import com.mailpilot.identity.access.domain.RoleGrant;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a user's active role assignments into token claims (plan 9.2, 9.3):
 * <ul>
 *   <li>tenant-wide assignment, grant scope ALL/WORKSPACE → {@code perms}</li>
 *   <li>workspace assignment, grant scope ALL/WORKSPACE → {@code perm_scopes} {@code perm@WS:<id>}</li>
 *   <li>grant scope TEAM/OWN → {@code perm@TEAM} / {@code perm@OWN}</li>
 *   <li>{@code ws}: all active workspaces of the tenant if any assignment is tenant-wide, else the
 *       assigned ones that are still active</li>
 * </ul>
 */
@Service
public class AccessResolver {

    private final RoleAssignmentRepository assignments;
    private final JdbcClient jdbc;
    private final Clock clock;

    public AccessResolver(RoleAssignmentRepository assignments, JdbcClient jdbc, Clock clock) {
        this.assignments = assignments;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AccessClaims resolve(UUID tenantId, UUID userId) {
        Instant now = clock.instant();
        List<RoleAssignment> active = (tenantId == null
                        ? assignments.findByTenantIdIsNullAndUserId(userId)
                        : assignments.findByTenantIdAndUserId(tenantId, userId))
                .stream().filter(a -> a.isActive(now)).toList();

        Set<String> roles = new TreeSet<>();
        Set<String> perms = new TreeSet<>();
        Set<String> scoped = new TreeSet<>();
        Set<UUID> assignedWorkspaces = new TreeSet<>();
        boolean tenantWide = false;
        for (RoleAssignment a : active) {
            roles.add(a.getRole().getCode());
            if (a.getWorkspaceId() == null) {
                tenantWide = true;
            } else {
                assignedWorkspaces.add(a.getWorkspaceId());
            }
            for (RoleGrant g : a.getRole().getGrants()) {
                if (!allowed(tenantId, g.getPermission())) {
                    continue;
                }
                PermissionScope scope = g.getScope();
                if (scope == PermissionScope.OWN || scope == PermissionScope.TEAM) {
                    scoped.add(g.getPermission() + "@" + scope.name());
                } else if (a.getWorkspaceId() == null) {
                    perms.add(g.getPermission());
                } else {
                    scoped.add(g.getPermission() + "@WS:" + a.getWorkspaceId());
                }
            }
        }
        // A tenant-wide grant makes narrower grants of the same permission redundant.
        scoped.removeIf(s -> perms.contains(s.substring(0, s.indexOf('@'))));

        List<UUID> workspaces = tenantId == null ? List.of() : workspaces(tenantId, tenantWide, assignedWorkspaces);
        return new AccessClaims(List.copyOf(roles), List.copyOf(perms), List.copyOf(scoped), workspaces);
    }

    /** Platform users get only platform permissions; tenant users never get platform permissions. */
    private static boolean allowed(UUID tenantId, String permission) {
        return tenantId == null
                ? PermissionCatalog.isPlatformPermission(permission)
                : PermissionCatalog.isTenantPermission(permission);
    }

    private List<UUID> workspaces(UUID tenantId, boolean tenantWide, Set<UUID> assigned) {
        List<UUID> activeInTenant = jdbc.sql(
                        "SELECT workspace_id FROM workspace_ref WHERE tenant_id = ? AND status = 'ACTIVE' ORDER BY workspace_id")
                .param(UuidBytes.toBytes(tenantId))
                .query((rs, i) -> UuidBytes.fromBytes(rs.getBytes(1)))
                .list();
        return tenantWide
                ? activeInTenant
                : activeInTenant.stream().filter(assigned::contains).toList();
    }
}
