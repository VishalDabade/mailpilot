package com.mailpilot.identity.tenancy.application;

import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.identity.access.application.SystemRoleSeeder;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.access.domain.RoleAssignment;
import com.mailpilot.identity.access.domain.RoleAssignmentRepository;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Identity's copy of tenant facts owned by platform-service: tenant status (sign-in rules), workspaces
 * (the {@code ws} claim) and the first Owner of a newly provisioned company.
 */
@Service
public class TenantLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TenantLifecycle.class);

    private final AccountProvisioning provisioning;
    private final UserAccountRepository accounts;
    private final RoleAssignmentRepository assignments;
    private final SystemRoleSeeder roles;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TenantEntitlements entitlements;

    public TenantLifecycle(
            AccountProvisioning provisioning,
            UserAccountRepository accounts,
            RoleAssignmentRepository assignments,
            SystemRoleSeeder roles,
            JdbcClient jdbc,
            Clock clock,
            TenantEntitlements entitlements) {
        this.entitlements = entitlements;
        this.provisioning = provisioning;
        this.accounts = accounts;
        this.assignments = assignments;
        this.roles = roles;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** {@code TenantProvisioned}: record the tenant and make the signing-up user its Owner (once). */
    @Transactional
    public void provisioned(UUID tenantId, String code, String status, UUID ownerUserId, UUID defaultWorkspaceId) {
        requireContext(tenantId);
        jdbc.sql(
                        """
                INSERT INTO tenant_state (tenant_id, code, status, updated_at) VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE status = VALUES(status), updated_at = VALUES(updated_at)""")
                .params(UuidBytes.toBytes(tenantId), code, status, Timestamp.from(clock.instant()))
                .update();
        if (defaultWorkspaceId != null) {
            provisioning.upsertWorkspace(tenantId, defaultWorkspaceId, "ACTIVE");
        }
        if (ownerUserId == null) {
            return;
        }
        boolean ownerOfThisTenant = accounts.findById(ownerUserId)
                .map(a -> tenantId.equals(a.getTenantId()))
                .orElse(false);
        if (!ownerOfThisTenant) {
            log.warn(
                    "TenantProvisioned {}: owner {} is not a user of this tenant; no role granted",
                    tenantId,
                    ownerUserId);
            return;
        }
        boolean alreadyOwner = assignments.findByTenantIdAndUserId(tenantId, ownerUserId).stream()
                .anyMatch(a -> SystemRoles.TENANT_OWNER.equals(a.getRole().getCode()));
        if (!alreadyOwner) {
            assignments.save(new RoleAssignment(
                    tenantId, ownerUserId, roles.systemRole(SystemRoles.TENANT_OWNER), null, null, null));
        }
        entitlements.reportUsers(tenantId);
    }

    /**
     * {@code TenantStatusChanged}: an operator suspended, reactivated or closed the company. Sign-in
     * and token renewal follow the new status ({@link TenantSignInPolicy}).
     */
    @Transactional
    public void statusChanged(UUID tenantId, String code, String status) {
        requireContext(tenantId);
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("TenantStatusChanged without a status");
        }
        jdbc.sql(
                        """
                INSERT INTO tenant_state (tenant_id, code, status, updated_at) VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE status = VALUES(status), updated_at = VALUES(updated_at)""")
                .params(
                        UuidBytes.toBytes(tenantId),
                        code == null ? tenantId.toString() : code,
                        status,
                        Timestamp.from(clock.instant()))
                .update();
        log.info("Tenant {} is now {}", tenantId, status);
    }

    /** {@code WorkspaceChanged}: keep the workspace list current. */
    @Transactional
    public void workspaceChanged(UUID tenantId, UUID workspaceId, String status) {
        requireContext(tenantId);
        provisioning.upsertWorkspace(tenantId, workspaceId, status);
    }

    private static void requireContext(UUID tenantId) {
        if (tenantId == null || !tenantId.equals(TenantContext.tenantId().orElse(null))) {
            throw new IllegalStateException("Tenant events must carry their tenant id");
        }
    }
}
