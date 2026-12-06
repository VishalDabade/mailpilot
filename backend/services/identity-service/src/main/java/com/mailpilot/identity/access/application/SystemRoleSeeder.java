package com.mailpilot.identity.access.application;

import com.mailpilot.identity.access.domain.PermissionScope;
import com.mailpilot.identity.access.domain.Role;
import com.mailpilot.identity.access.domain.RoleGrant;
import com.mailpilot.identity.access.domain.RoleRepository;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates or updates the system roles so the database matches {@link SystemRoles}. */
@Service
public class SystemRoleSeeder {

    private final RoleRepository roles;

    public SystemRoleSeeder(RoleRepository roles) {
        this.roles = roles;
    }

    @Transactional
    public void synchronise() {
        for (SystemRoles.Definition d : SystemRoles.ALL) {
            Role role =
                    roles.findSystemRole(d.code()).orElseGet(() -> Role.system(d.code(), d.name(), d.description()));
            Set<RoleGrant> grants = d.permissions().stream()
                    .map(p -> new RoleGrant(p, PermissionScope.ALL))
                    .collect(Collectors.toSet());
            role.update(d.name(), d.description(), grants);
            roles.save(role);
        }
    }

    @Transactional(readOnly = true)
    public Role systemRole(String code) {
        return roles.findSystemRole(code).orElseThrow(() -> new IllegalStateException("System role missing: " + code));
    }
}
