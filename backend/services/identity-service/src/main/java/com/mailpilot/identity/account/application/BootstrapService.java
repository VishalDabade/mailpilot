package com.mailpilot.identity.account.application;

import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.Permission;
import com.mailpilot.identity.account.domain.PermissionCatalog;
import com.mailpilot.identity.account.domain.PermissionRepository;
import com.mailpilot.identity.account.domain.Role;
import com.mailpilot.identity.account.domain.RoleRepository;
import com.mailpilot.identity.account.domain.RoleTemplates;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** First-start data: the default roles, and the first Super Admin. */
@Service
public class BootstrapService {

    private static final Logger log = LoggerFactory.getLogger(BootstrapService.class);

    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder passwords;
    private final PermissionRepository permissions;

    public BootstrapService(
            UserAccountRepository users,
            RoleRepository roles,
            PasswordEncoder passwords,
            PermissionRepository permissions) {
        this.users = users;
        this.roles = roles;
        this.passwords = passwords;
        this.permissions = permissions;
    }

    /**
     * Brings the permission table in step with the code catalog: new permissions are added (switched
     * on), texts follow the code, the status chosen by administrators stays. Permissions this version no
     * longer has are removed, with every grant and exception of them.
     */
    @Transactional
    public void ensurePermissions() {
        Map<String, Permission> stored = new HashMap<>();
        permissions.findAll().forEach(p -> stored.put(p.getCode(), p));
        int order = 0;
        for (PermissionCatalog.Permission entry : PermissionCatalog.ALL) {
            order++;
            Permission existing = stored.remove(entry.code());
            if (existing == null) {
                permissions.save(new Permission(entry, order));
            } else {
                existing.follow(entry, order);
            }
        }
        if (!stored.isEmpty()) {
            permissions.deleteAll(stored.values());
            log.info("Permissions no longer in the catalog removed: {}", stored.keySet());
        }
        List<String> codes = PermissionCatalog.ALL.stream()
                .map(PermissionCatalog.Permission::code)
                .toList();
        int grants = roles.removeGrantsOutside(codes);
        int overrides = roles.removeOverridesOutside(codes);
        if (grants + overrides > 0) {
            log.info(
                    "Removed {} role grant(s) and {} user exception(s) of permissions no longer in the catalog",
                    grants,
                    overrides);
        }
    }

    /** Adds missing default roles; existing ones follow the templates of this version. */
    @Transactional
    public void ensureRoles() {
        for (RoleTemplates.Template t : RoleTemplates.ALL) {
            roles.findByCode(t.code())
                    .ifPresentOrElse(
                            existing -> {
                                if (existing.followTemplate(t.name(), t.description(), t.permissions())) {
                                    log.info("Default role {} updated to its template", t.code());
                                }
                            },
                            () -> roles.save(Role.system(t.code(), t.name(), t.description(), t.permissions())));
        }
    }

    /**
     * Creates the first Super Admin when there is no user at all. They must change the configured
     * password at their first sign-in.
     */
    @Transactional
    public void ensureFirstAdmin(String email, String name, String password) {
        if (users.count() > 0) {
            return;
        }
        if (email == null || email.isBlank() || name == null || name.isBlank()) {
            throw new IllegalStateException("Set mailpilot.identity.bootstrap.admin.email and .name");
        }
        List<String> problems = PasswordPolicy.violations(password, null, null);
        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "mailpilot.identity.bootstrap.admin.password is not acceptable: " + String.join(" ", problems));
        }
        Role superAdmin = roles.findByCode(RoleTemplates.SUPER_ADMIN).orElseThrow();
        UserAccount admin = UserAccount.firstAdmin(email, name, passwords.encode(password), superAdmin);
        users.save(admin);
        log.warn(
                "Created the first Super Admin {}: the password must be changed at the first sign-in",
                admin.getEmail());
    }
}
