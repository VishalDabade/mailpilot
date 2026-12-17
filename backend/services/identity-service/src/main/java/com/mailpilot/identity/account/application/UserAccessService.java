package com.mailpilot.identity.account.application;

import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.application.AccessViews.Caller;
import com.mailpilot.identity.account.application.AccessViews.OverrideView;
import com.mailpilot.identity.account.application.AccessViews.RoleRef;
import com.mailpilot.identity.account.application.AccessViews.UserAccessView;
import com.mailpilot.identity.account.domain.PermissionOverride;
import com.mailpilot.identity.account.domain.Role;
import com.mailpilot.identity.account.domain.RoleRepository;
import com.mailpilot.identity.account.domain.RoleTemplates;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A user's roles and single-user exceptions. Same rules as the rest of user administration: nobody
 * changes their own access, Super Admin accounts and the Super Admin role are for Super Admins, the last
 * active Super Admin keeps the role, and nobody gives more than they have (AccessPolicy). The user's
 * tokens follow within 15 minutes.
 */
@Service
public class UserAccessService {

    private static final Logger log = LoggerFactory.getLogger(UserAccessService.class);

    public static final String ACCESS_CHANGED_EVENT = "identity.user.access-changed.v1";
    public static final String ROLE_REQUIRED = "ROLE_REQUIRED";

    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final AccessPolicy policy;
    private final PermissionChanges history;
    private final EventPublisher events;
    private final AccountNotifications notifications;
    private final Clock clock;

    public UserAccessService(
            UserAccountRepository users,
            RoleRepository roles,
            AccessPolicy policy,
            PermissionChanges history,
            EventPublisher events,
            Clock clock,
            AccountNotifications notifications) {
        this.notifications = notifications;
        this.users = users;
        this.roles = roles;
        this.policy = policy;
        this.history = history;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UserAccessView get(UUID userId) {
        return view(load(userId));
    }

    @Transactional
    public UserAccessView assignRoles(Caller caller, UUID userId, long expectedVersion, Collection<UUID> roleIds) {
        UserAccount user = loadForChange(caller, userId, expectedVersion);
        Set<UUID> wanted = new LinkedHashSet<>(roleIds);
        if (wanted.isEmpty()) {
            throw new BusinessRuleException(ROLE_REQUIRED, "Every user needs at least one role");
        }
        List<Role> found = roles.findAllById(wanted);
        if (found.size() != wanted.size()) {
            throw new BusinessRuleException(UserAdminService.ROLE_NOT_FOUND, "One of the chosen roles does not exist");
        }
        Set<UUID> before = user.getRoles().stream().map(Role::getId).collect(Collectors.toSet());
        List<Role> added =
                found.stream().filter(r -> !before.contains(r.getId())).toList();
        List<Role> removed = user.getRoles().stream()
                .filter(r -> !wanted.contains(r.getId()))
                .toList();
        boolean superAdminChanges = added.stream().anyMatch(UserAccessService::isSuperAdminRole)
                || removed.stream().anyMatch(UserAccessService::isSuperAdminRole);
        if (superAdminChanges && !caller.isSuperAdmin()) {
            throw new BusinessRuleException(
                    UserAdminService.SUPER_ADMIN_ONLY, "Only a Super Admin can give or take the Super Admin role");
        }
        if (removed.stream().anyMatch(UserAccessService::isSuperAdminRole)
                && user.getStatus() == UserStatus.ACTIVE
                && users.countWithRole(RoleTemplates.SUPER_ADMIN, Set.of(UserStatus.ACTIVE)) <= 1) {
            throw new BusinessRuleException(
                    UserAdminService.LAST_SUPER_ADMIN,
                    "This is the only active Super Admin; make someone else Super Admin first");
        }
        policy.checkRolesToGive(policy.giver(caller), added);
        if (added.isEmpty() && removed.isEmpty()) {
            return view(user);
        }
        user.replaceRoles(found);
        users.flush();
        Instant now = now();
        history.roleAssignments(
                caller.userId(),
                now,
                userId,
                user.getName(),
                added.stream().map(Role::getName).toList(),
                removed.stream().map(Role::getName).toList());
        changed(user, "roles");
        log.info("Roles of user {} changed by {}", userId, caller.userId());
        return view(user);
    }

    /** One permission's exception as asked for: GRANT with a scope, or DENY. */
    public record OverrideRequest(String permission, String effect, String scope) {}

    /** Replaces the user's exceptions with these. */
    @Transactional
    public UserAccessView setOverrides(
            Caller caller, UUID userId, long expectedVersion, Collection<OverrideRequest> requested) {
        UserAccount user = loadForChange(caller, userId, expectedVersion);
        Instant now = now();
        Map<String, PermissionOverride> wanted = new LinkedHashMap<>();
        for (OverrideRequest r : requested) {
            String scope = r.scope() == null || r.scope().isBlank() ? Role.ALL : r.scope();
            if (wanted.put(
                            r.permission(),
                            new PermissionOverride(
                                    PermissionOverride.Effect.valueOf(r.effect()), scope, caller.userId(), now))
                    != null) {
                throw new BusinessRuleException(
                        AccessPolicy.UNKNOWN_PERMISSION, "Each permission can have only one exception");
            }
        }
        Map<String, PermissionOverride> before = user.getOverrides();
        policy.checkOverrides(policy.giver(caller), wanted, before);
        user.replaceOverrides(wanted);
        users.flush();
        Map<String, PermissionOverride> after = user.getOverrides();
        history.userOverrides(caller.userId(), now, userId, user.getName(), before, after);
        if (!after.equals(before)) {
            changed(user, "exceptions");
            log.info("Exceptions of user {} changed by {}", userId, caller.userId());
        }
        return view(user);
    }

    private UserAccount loadForChange(Caller caller, UUID userId, long expectedVersion) {
        if (caller.userId().equals(userId)) {
            throw new BusinessRuleException(
                    UserAdminService.CANNOT_CHANGE_OWN_ACCESS,
                    "You cannot change your own access; ask another administrator");
        }
        UserAccount user = load(userId);
        UserAdminService.requireMayManage(caller, user);
        if (user.getVersion() != expectedVersion) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "The user was changed by someone else; reload and try again");
        }
        return user;
    }

    private void changed(UserAccount user, String what) {
        events.publish(
                ACCESS_CHANGED_EVENT,
                "user/" + user.getId(),
                Map.of("userId", user.getId(), "roles", List.copyOf(user.roleCodes())));
        notifications.accessChanged(user, what);
    }

    private UserAccount load(UUID id) {
        return users.findById(id)
                .orElseThrow(() -> new NotFoundException(UserAdminService.USER_NOT_FOUND, "User not found"));
    }

    private static boolean isSuperAdminRole(Role r) {
        return r.getCode().equals(RoleTemplates.SUPER_ADMIN);
    }

    private UserAccessView view(UserAccount u) {
        Map<String, PermissionOverride> overrides = u.getOverrides();
        Map<UUID, String> names = new HashMap<>();
        users.findAllById(overrides.values().stream()
                        .map(PermissionOverride::getGrantedBy)
                        .collect(Collectors.toSet()))
                .forEach(g -> names.put(g.getId(), g.getName()));
        List<OverrideView> overrideViews = overrides.entrySet().stream()
                .map(e -> new OverrideView(
                        e.getKey(),
                        e.getValue().getEffect().name(),
                        e.getValue().getScope(),
                        e.getValue().getGrantedBy(),
                        names.get(e.getValue().getGrantedBy()),
                        e.getValue().getGrantedAt()))
                .toList();
        List<RoleRef> roleRefs = u.getRoles().stream()
                .map(r -> new RoleRef(r.getId(), r.getCode(), r.getName()))
                .sorted(Comparator.comparing(RoleRef::name))
                .toList();
        return new UserAccessView(
                u.getId(), u.getVersion(), roleRefs, overrideViews, policy.of(u).grants());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
