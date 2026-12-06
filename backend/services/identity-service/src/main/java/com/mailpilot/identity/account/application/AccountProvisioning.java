package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.identity.access.application.SystemRoleSeeder;
import com.mailpilot.identity.access.domain.RoleAssignment;
import com.mailpilot.identity.access.domain.RoleAssignmentRepository;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates accounts with their first role. Sign-up and invitations build on this in the next slices. */
@Service
public class AccountProvisioning {

    private final UserAccountRepository accounts;
    private final RoleAssignmentRepository assignments;
    private final SystemRoleSeeder roles;
    private final PasswordEncoder passwords;
    private final JdbcClient jdbc;
    private final Clock clock;

    public AccountProvisioning(
            UserAccountRepository accounts,
            RoleAssignmentRepository assignments,
            SystemRoleSeeder roles,
            PasswordEncoder passwords,
            JdbcClient jdbc,
            Clock clock) {
        this.accounts = accounts;
        this.assignments = assignments;
        this.roles = roles;
        this.passwords = passwords;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Creates a platform operator with a system platform role, unless the email is taken. */
    @Transactional
    public Optional<UserAccount> createPlatformUser(String email, String name, String password, String roleCode) {
        if (accounts.findActiveByEmail(UserAccount.normalize(email)).isPresent()) {
            return Optional.empty();
        }
        UserAccount account = UserAccount.platformUser(email, name);
        account.setPasswordHash(passwords.encode(password));
        account.markEmailVerified(clock.instant());
        accounts.save(account);
        assignments.save(new RoleAssignment(null, account.getId(), roles.systemRole(roleCode), null, null, null));
        return Optional.of(account);
    }

    /** Creates an active tenant user with a tenant-wide or workspace system role, unless the email is taken. */
    @Transactional
    public Optional<UserAccount> createTenantUser(
            UUID tenantId, String email, String name, String password, String roleCode, UUID workspaceId) {
        if (accounts.findActiveByEmail(UserAccount.normalize(email)).isPresent()) {
            return Optional.empty();
        }
        UserAccount account = UserAccount.tenantUser(tenantId, email, name, UserStatus.ACTIVE);
        account.setPasswordHash(passwords.encode(password));
        account.markEmailVerified(clock.instant());
        accounts.save(account);
        assignments.save(
                new RoleAssignment(tenantId, account.getId(), roles.systemRole(roleCode), workspaceId, null, null));
        return Optional.of(account);
    }

    /**
     * Records a workspace of a tenant (normally from platform events). A row of another tenant with the
     * same id is never changed.
     */
    @Transactional
    public void upsertWorkspace(UUID tenantId, UUID workspaceId, String status) {
        jdbc.sql(
                        """
                INSERT INTO workspace_ref (workspace_id, tenant_id, status, updated_at) VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    status = IF(tenant_id = VALUES(tenant_id), VALUES(status), status),
                    updated_at = IF(tenant_id = VALUES(tenant_id), VALUES(updated_at), updated_at)""")
                .params(
                        UuidBytes.toBytes(workspaceId),
                        UuidBytes.toBytes(tenantId),
                        status,
                        Timestamp.from(clock.instant()))
                .update();
    }
}
