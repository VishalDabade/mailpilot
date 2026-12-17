package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.application.AccessViews.Caller;
import com.mailpilot.identity.account.application.AccessViews.PermissionView;
import com.mailpilot.identity.account.application.AccessViews.RoleView;
import com.mailpilot.identity.account.domain.Permission;
import com.mailpilot.identity.account.domain.PermissionChange.Change;
import com.mailpilot.identity.account.domain.PermissionChange.TargetType;
import com.mailpilot.identity.account.domain.PermissionRepository;
import com.mailpilot.identity.account.domain.Role;
import com.mailpilot.identity.account.domain.RoleRepository;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Roles and the permission catalog. The five default roles follow the code and cannot be edited;
 * administrators create, edit and delete custom roles, and switch single permissions off for everyone.
 * Every change is written to the permission change history.
 */
@Service
public class RoleService {

    private static final Logger log = LoggerFactory.getLogger(RoleService.class);

    public static final String ROLE_NOT_FOUND = "ROLE_NOT_FOUND";
    public static final String ROLE_NAME_TAKEN = "ROLE_NAME_TAKEN";
    public static final String DEFAULT_ROLE_READ_ONLY = "DEFAULT_ROLE_READ_ONLY";
    public static final String ROLE_IN_USE = "ROLE_IN_USE";
    public static final String PERMISSION_NOT_FOUND = "PERMISSION_NOT_FOUND";
    public static final String PERMISSION_LOCKED = "PERMISSION_LOCKED";

    private static final int NAMES_SHOWN = 5;

    private final RoleRepository roles;
    private final UserAccountRepository users;
    private final PermissionRepository permissions;
    private final AccessPolicy policy;
    private final PermissionChanges history;
    private final Clock clock;

    public RoleService(
            RoleRepository roles,
            UserAccountRepository users,
            PermissionRepository permissions,
            AccessPolicy policy,
            PermissionChanges history,
            Clock clock) {
        this.roles = roles;
        this.users = users;
        this.permissions = permissions;
        this.policy = policy;
        this.history = history;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RoleView> list() {
        Map<UUID, Long> counts = new HashMap<>();
        users.countUsersPerRole().forEach(row -> counts.put((UUID) row[0], (Long) row[1]));
        return roles.findAll().stream()
                .sorted(Comparator.comparing(Role::isSystemRole).reversed().thenComparing(Role::getName))
                .map(r -> view(r, counts.getOrDefault(r.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public RoleView get(UUID id) {
        Role role = load(id);
        return view(role, users.findHolders(id).size());
    }

    /** A custom role. Its code comes from the name and never changes. */
    @Transactional
    public RoleView create(Caller caller, String name, String description, Map<String, String> grants) {
        String cleanName = name.trim();
        requireNameFree(cleanName, null);
        policy.checkRoleGrants(policy.giver(caller), grants, Map.of());
        Role role = Role.custom(uniqueCode(cleanName), cleanName, blankToNull(description), grants);
        try {
            role = roles.saveAndFlush(role);
        } catch (DataIntegrityViolationException e) {
            throw nameTaken(); // a concurrent create with the same name (ux_role_name)
        }
        Instant now = now();
        history.record(
                caller.userId(),
                now,
                TargetType.ROLE,
                role.getId().toString(),
                role.getName(),
                null,
                Change.ROLE_CREATED,
                null);
        history.roleGrants(caller.userId(), now, role.getId(), role.getName(), Map.of(), role.getGrants());
        log.info("Role {} created by {} with {} permission(s)", role.getCode(), caller.userId(), grants.size());
        return view(role, 0);
    }

    /** Changes name, description and permissions; users holding the role get the change within 15 minutes. */
    @Transactional
    public RoleView update(
            Caller caller, UUID id, long expectedVersion, String name, String description, Map<String, String> grants) {
        Role role = load(id);
        if (role.isSystemRole()) {
            throw new BusinessRuleException(
                    DEFAULT_ROLE_READ_ONLY, "Default roles cannot be changed; copy this role and change the copy");
        }
        if (role.getVersion() != expectedVersion) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "The role was changed by someone else; reload and try again");
        }
        String cleanName = name.trim();
        requireNameFree(cleanName, id);
        Map<String, String> before = role.getGrants();
        policy.checkRoleGrants(policy.giver(caller), grants, before);
        String oldName = role.getName();
        role.edit(cleanName, blankToNull(description), grants);
        try {
            roles.flush();
        } catch (DataIntegrityViolationException e) {
            throw nameTaken();
        }
        Instant now = now();
        if (!oldName.equals(cleanName)) {
            history.record(
                    caller.userId(),
                    now,
                    TargetType.ROLE,
                    id.toString(),
                    cleanName,
                    null,
                    Change.ROLE_RENAMED,
                    oldName + " → " + cleanName);
        }
        history.roleGrants(caller.userId(), now, id, cleanName, before, role.getGrants());
        log.info("Role {} changed by {}", role.getCode(), caller.userId());
        return view(role, users.findHolders(id).size());
    }

    /** Only custom roles that nobody holds; the history keeps the role's name. */
    @Transactional
    public void delete(Caller caller, UUID id) {
        Role role = load(id);
        if (role.isSystemRole()) {
            throw new BusinessRuleException(DEFAULT_ROLE_READ_ONLY, "Default roles cannot be deleted");
        }
        List<UserAccount> holders = users.findHolders(id);
        if (!holders.isEmpty()) {
            List<String> names = holders.stream()
                    .map(UserAccount::getName)
                    .limit(NAMES_SHOWN)
                    .toList();
            String more = holders.size() > NAMES_SHOWN ? " and " + (holders.size() - NAMES_SHOWN) + " more" : "";
            throw new ConflictException(
                    ROLE_IN_USE,
                    holders.size() + " user(s) hold this role (" + String.join(", ", names) + more
                            + "); give them another role first");
        }
        Instant now = now();
        role.markDeleted(now);
        roles.flush();
        history.record(
                caller.userId(), now, TargetType.ROLE, id.toString(), role.getName(), null, Change.ROLE_DELETED, null);
        log.info("Role {} deleted by {}", role.getCode(), caller.userId());
    }

    @Transactional(readOnly = true)
    public List<PermissionView> permissions() {
        return permissions.findAllByOrderBySortOrder().stream()
                .map(RoleService::view)
                .toList();
    }

    /**
     * Switches a permission on or off for everyone, Super Admin included. Tokens follow within 15
     * minutes. The access module's permissions stay on, or nobody could switch anything on again.
     */
    @Transactional
    public PermissionView changeStatus(Caller caller, String code, String newStatus) {
        Permission.Status status = Permission.Status.valueOf(newStatus);
        Permission permission = permissions
                .findById(code)
                .orElseThrow(() -> new NotFoundException(PERMISSION_NOT_FOUND, "MailPilot has no such permission"));
        if (permission.isLocked() && status == Permission.Status.INACTIVE) {
            throw new BusinessRuleException(
                    PERMISSION_LOCKED,
                    "Permissions of Team & roles cannot be switched off: nobody could switch them on again");
        }
        Instant now = now();
        if (permission.changeStatus(status, caller.userId(), now)) {
            history.record(
                    caller.userId(),
                    now,
                    TargetType.PERMISSION,
                    code,
                    permission.getName(),
                    code,
                    status == Permission.Status.ACTIVE ? Change.ACTIVATED : Change.DEACTIVATED,
                    null);
            log.info("Permission {} set to {} by {}", code, status, caller.userId());
        }
        return view(permission);
    }

    private void requireNameFree(String name, UUID self) {
        roles.findByNameIgnoreCase(name).filter(r -> !r.getId().equals(self)).ifPresent(r -> {
            throw nameTaken();
        });
    }

    private static ConflictException nameTaken() {
        return new ConflictException(ROLE_NAME_TAKEN, "A role with this name already exists");
    }

    /** CONTENT_WRITERS from "Content writers"; a number is added when the code is taken. */
    private String uniqueCode(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "ROLE";
        }
        base = base.length() > 50 ? base.substring(0, 50) : base;
        String code = base;
        for (int n = 2; roles.findByCode(code).isPresent(); n++) {
            code = base + "_" + n;
        }
        return code;
    }

    private Role load(UUID id) {
        return roles.findById(id).orElseThrow(() -> new NotFoundException(ROLE_NOT_FOUND, "Role not found"));
    }

    private static RoleView view(Role r, long userCount) {
        return new RoleView(
                r.getId(),
                r.getCode(),
                r.getName(),
                r.getDescription(),
                r.isSystemRole(),
                r.getGrants(),
                userCount,
                Objects.requireNonNullElse(r.getVersion(), 0L));
    }

    private static PermissionView view(Permission p) {
        return new PermissionView(
                p.getCode(),
                p.getModule(),
                p.getSubmodule(),
                p.getAction(),
                p.getName(),
                p.getDescription(),
                p.isOwnScope(),
                p.getStatus().name(),
                p.isLocked(),
                p.getUpdatedAt());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
