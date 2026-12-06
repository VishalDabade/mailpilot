package com.mailpilot.identity.access.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.identity.access.domain.PermissionScope;
import com.mailpilot.identity.access.domain.Role;
import com.mailpilot.identity.access.domain.RoleAssignment;
import com.mailpilot.identity.access.domain.RoleAssignmentRepository;
import com.mailpilot.identity.access.domain.RoleGrant;
import com.mailpilot.identity.access.domain.RoleRepository;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Roles and role assignments of the caller's company (modules 4.1-4.3). Rules:
 *
 * <ul>
 *   <li>nobody grants what they do not hold themselves (no privilege escalation);
 *   <li>only an Owner grants or removes the Owner role, and a company always keeps one active Owner;
 *   <li>workspace-scoped assignments name an active workspace of the company.
 * </ul>
 *
 * Changes reach tokens at the next renewal (access tokens live 10 minutes).
 */
@Service
public class AccessAdministration {

    public static final String ROLE_ASSIGNMENT_CHANGED = "RoleAssignmentChanged";

    /** Scopes a custom role may use; WORKSPACE comes from the assignment, BRAND arrives with brands. */
    static final Set<PermissionScope> CUSTOM_SCOPES =
            EnumSet.of(PermissionScope.ALL, PermissionScope.TEAM, PermissionScope.OWN);

    private final RoleRepository roles;
    private final RoleAssignmentRepository assignments;
    private final UserAccountRepository accounts;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    public AccessAdministration(
            RoleRepository roles,
            RoleAssignmentRepository assignments,
            UserAccountRepository accounts,
            OutboxEventPublisher events,
            AuditRecorder audit,
            JdbcClient jdbc,
            Clock clock) {
        this.roles = roles;
        this.assignments = assignments;
        this.accounts = accounts;
        this.events = events;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record GrantView(String permission, String scope) {}

    public record RoleView(
            UUID id,
            String code,
            String name,
            String description,
            boolean system,
            List<GrantView> grants,
            long users,
            Long version) {}

    public record PermissionGroup(String label, List<String> permissions) {}

    public record RoleInput(String name, String description, List<GrantView> grants) {}

    public record AssignmentInput(UUID roleId, UUID workspaceId, Instant expiresAt) {}

    public record AssignmentView(
            UUID id, UUID roleId, String roleCode, String roleName, UUID workspaceId, Instant expiresAt) {}

    // ---- roles -----------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<RoleView> listRoles() {
        UUID tenantId = TenantContext.requireTenantId();
        Map<UUID, Long> counts = new LinkedHashMap<>();
        for (RoleAssignment a : assignments.findByTenantId(tenantId)) {
            counts.merge(a.getRole().getId(), 1L, Long::sum);
        }
        List<RoleView> views = new ArrayList<>();
        roles.findSystemRoles().stream()
                .filter(r ->
                        r.getGrants().stream().allMatch(g -> PermissionCatalog.isTenantPermission(g.getPermission())))
                .sorted(Comparator.comparingInt(r -> SystemRoles.order(r.getCode())))
                .forEach(r -> views.add(view(r, counts.getOrDefault(r.getId(), 0L))));
        roles.findCustomRoles(tenantId).forEach(r -> views.add(view(r, counts.getOrDefault(r.getId(), 0L))));
        return views;
    }

    public List<PermissionGroup> permissionGroups() {
        return PermissionCatalog.TENANT_GROUPS.entrySet().stream()
                .map(e -> new PermissionGroup(e.getKey(), e.getValue()))
                .toList();
    }

    @Transactional
    public RoleView createRole(RoleInput input) {
        UUID tenantId = TenantContext.requireTenantId();
        Set<RoleGrant> grants = grants(input.grants());
        Role role = Role.custom(
                tenantId,
                "CUSTOM_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                input.name().strip(),
                blankToNull(input.description()),
                grants);
        try {
            roles.saveAndFlush(role);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ConflictException(ErrorCodes.DUPLICATE, "Try saving the role again.");
        }
        audit.record(
                "identity.role.created",
                "Role",
                role.getId(),
                Map.of("name", role.getName(), "permissions", grants.size()));
        return view(role, 0);
    }

    @Transactional
    public RoleView updateRole(UUID id, RoleInput input) {
        Role role = customRole(id);
        role.update(input.name().strip(), blankToNull(input.description()), grants(input.grants()));
        roles.flush();
        audit.record(
                "identity.role.updated",
                "Role",
                id,
                Map.of("name", role.getName(), "permissions", role.getGrants().size()));
        return view(role, assignments.countByTenantIdAndRole_Id(TenantContext.requireTenantId(), id));
    }

    @Transactional
    public void deleteRole(UUID id) {
        Role role = customRole(id);
        long users = assignments.countByTenantIdAndRole_Id(TenantContext.requireTenantId(), id);
        if (users > 0) {
            throw new BusinessRuleException(
                    ErrorCodes.CONFLICT,
                    "This role is assigned to " + users + " " + (users == 1 ? "person" : "people")
                            + ". Remove it from them first.");
        }
        roles.delete(role);
        audit.record("identity.role.deleted", "Role", id, Map.of("name", role.getName()));
    }

    private Role customRole(UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        Role role = roles.findUsable(tenantId, id).orElseThrow(() -> new NotFoundException("Role not found."));
        if (role.isSystemRole() || !tenantId.equals(role.getTenantId())) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "Built-in roles cannot be changed.");
        }
        return role;
    }

    private Set<RoleGrant> grants(List<GrantView> input) {
        if (input == null || input.isEmpty()) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Choose at least one permission.");
        }
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        Set<RoleGrant> grants = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        for (GrantView g : input) {
            if (!PermissionCatalog.isTenantPermission(g.permission())) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown permission: " + g.permission());
            }
            PermissionScope scope;
            try {
                scope = PermissionScope.valueOf(g.scope() == null ? "ALL" : g.scope());
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown scope: " + g.scope());
            }
            if (!CUSTOM_SCOPES.contains(scope)) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Use the scope ALL, TEAM or OWN.");
            }
            if (!me.hasPermission(g.permission())) {
                throw new PermissionDeniedException(
                        ErrorCodes.PERMISSION_DENIED,
                        "You cannot give a permission you do not have: " + g.permission());
            }
            if (seen.add(g.permission())) {
                grants.add(new RoleGrant(g.permission(), scope));
            }
        }
        return grants;
    }

    private static RoleView view(Role r, long users) {
        List<GrantView> grants = r.getGrants().stream()
                .sorted(Comparator.comparing(RoleGrant::getPermission))
                .map(g -> new GrantView(g.getPermission(), g.getScope().name()))
                .toList();
        return new RoleView(
                r.getId(),
                r.getCode(),
                r.getName(),
                r.getDescription(),
                r.isSystemRole(),
                grants,
                users,
                r.getVersion());
    }

    // ---- assignments -----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<AssignmentView> assignmentsOf(UUID userId) {
        UUID tenantId = TenantContext.requireTenantId();
        return assignments.findByTenantIdAndUserId(tenantId, userId).stream()
                .map(AccessAdministration::view)
                .sorted(Comparator.comparing(AssignmentView::roleName))
                .toList();
    }

    /**
     * Replaces all role assignments of a person in the caller's company. Joins the caller's transaction
     * (also used when inviting).
     */
    @Transactional
    public List<AssignmentView> replaceAssignments(UUID userId, List<AssignmentInput> wanted) {
        UUID tenantId = TenantContext.requireTenantId();
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        accounts.findInTenant(tenantId, userId).orElseThrow(() -> new NotFoundException("Person not found."));
        List<AssignmentInput> input =
                wanted == null ? List.of() : wanted.stream().distinct().toList();
        if (input.isEmpty()) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Give the person at least one role.");
        }

        List<RoleAssignment> current = assignments.findByTenantIdAndUserId(tenantId, userId);
        Set<Key> currentKeys = new HashSet<>();
        current.forEach(a -> currentKeys.add(new Key(a.getRole().getId(), a.getWorkspaceId(), a.getExpiresAt())));
        Set<Key> wantedKeys = new HashSet<>();
        List<Role> wantedRoles = new ArrayList<>();
        Instant now = clock.instant();
        for (AssignmentInput in : input) {
            Role role = roles.findUsable(tenantId, Objects.requireNonNull(in.roleId(), "roleId"))
                    .filter(r -> r.getGrants().stream()
                            .allMatch(g -> PermissionCatalog.isTenantPermission(g.getPermission())))
                    .orElseThrow(() -> new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown role."));
            if (in.workspaceId() != null && !activeWorkspace(tenantId, in.workspaceId())) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown workspace.");
            }
            if (in.expiresAt() != null && !in.expiresAt().isAfter(now)) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Choose an expiry date in the future.");
            }
            Key key = new Key(role.getId(), in.workspaceId(), in.expiresAt());
            if (!currentKeys.contains(key)) {
                requireMayGrant(me, role); // only new grants are checked; keeping existing ones is allowed
            }
            wantedKeys.add(key);
            wantedRoles.add(role);
        }

        boolean ownerBefore = current.stream().anyMatch(a -> isOwner(a.getRole()));
        boolean ownerAfter = wantedRoles.stream().anyMatch(AccessAdministration::isOwner);
        if (ownerBefore != ownerAfter && !me.roles().contains(SystemRoles.TENANT_OWNER)) {
            throw new PermissionDeniedException(
                    ErrorCodes.PERMISSION_DENIED, "Only an Owner can give or remove the Owner role.");
        }
        if (ownerBefore && !ownerAfter) {
            requireAnotherOwner(tenantId, userId);
        }

        for (RoleAssignment a : current) {
            if (!wantedKeys.contains(new Key(a.getRole().getId(), a.getWorkspaceId(), a.getExpiresAt()))) {
                assignments.delete(a);
            }
        }
        assignments.flush();
        for (int i = 0; i < input.size(); i++) {
            AssignmentInput in = input.get(i);
            if (!currentKeys.contains(new Key(in.roleId(), in.workspaceId(), in.expiresAt()))) {
                assignments.save(new RoleAssignment(
                        tenantId, userId, wantedRoles.get(i), in.workspaceId(), in.expiresAt(), me.userId()));
            }
        }
        assignments.flush();

        List<AssignmentView> after = assignmentsOf(userId);
        audit.record(
                "identity.user.roles_changed",
                "UserAccount",
                userId,
                Map.of(
                        "roles",
                        after.stream()
                                .map(a -> a.roleName() + (a.workspaceId() == null ? "" : " (workspace)"))
                                .toList()));
        events.publish(ROLE_ASSIGNMENT_CHANGED, 1, "UserAccount", userId, Map.of("userId", userId.toString()));
        return after;
    }

    /** Throws unless another active, unexpired Owner remains. Also used before deactivating a person. */
    public void requireAnotherOwner(UUID tenantId, UUID leavingUserId) {
        Instant now = clock.instant();
        long others = assignments.findByTenantId(tenantId).stream()
                .filter(a -> isOwner(a.getRole())
                        && a.isActive(now)
                        && !a.getUserId().equals(leavingUserId))
                .map(RoleAssignment::getUserId)
                .distinct()
                .filter(id -> accounts.findById(id)
                        .map(u -> u.getStatus() == UserStatus.ACTIVE && !u.isDeleted())
                        .orElse(false))
                .count();
        if (others == 0) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION,
                    "A company needs at least one active Owner. Make someone else Owner first.");
        }
    }

    public boolean isOwnerOf(UUID tenantId, UUID userId) {
        return assignments.findByTenantIdAndUserId(tenantId, userId).stream().anyMatch(a -> isOwner(a.getRole()));
    }

    private static void requireMayGrant(MailPilotPrincipal me, Role role) {
        if (isOwner(role) && !me.roles().contains(SystemRoles.TENANT_OWNER)) {
            throw new PermissionDeniedException(ErrorCodes.PERMISSION_DENIED, "Only an Owner can give the Owner role.");
        }
        for (RoleGrant g : role.getGrants()) {
            if (!me.hasPermission(g.getPermission())) {
                throw new PermissionDeniedException(
                        ErrorCodes.PERMISSION_DENIED,
                        "You cannot give the role " + role.getName() + ": it includes permissions you do not have.");
            }
        }
    }

    private boolean activeWorkspace(UUID tenantId, UUID workspaceId) {
        return jdbc.sql(
                                "SELECT COUNT(*) FROM workspace_ref WHERE tenant_id = ? AND workspace_id = ? AND status = 'ACTIVE'")
                        .params(UuidBytes.toBytes(tenantId), UuidBytes.toBytes(workspaceId))
                        .query(Long.class)
                        .single()
                > 0;
    }

    private static boolean isOwner(Role role) {
        return role.isSystemRole() && SystemRoles.TENANT_OWNER.equals(role.getCode());
    }

    private static AssignmentView view(RoleAssignment a) {
        return new AssignmentView(
                a.getId(),
                a.getRole().getId(),
                a.getRole().getCode(),
                a.getRole().getName(),
                a.getWorkspaceId(),
                a.getExpiresAt());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private record Key(UUID roleId, UUID workspaceId, Instant expiresAt) {}
}
