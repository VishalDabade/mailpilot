package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.identity.account.domain.EffectiveAccess;
import com.mailpilot.identity.account.domain.PermissionCatalog;
import com.mailpilot.identity.account.domain.PermissionOverride;
import com.mailpilot.identity.account.domain.PermissionRepository;
import com.mailpilot.identity.account.domain.Role;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Works out what a user may do, and the rules for giving access to others.
 *
 * <p>Nobody can give more than they have: a caller who is not Super Admin may only grant permissions
 * (and scopes) they hold themselves, and only give roles whose every permission they hold. Otherwise an
 * Admin could make a role with system permissions and hand it to a colleague.
 */
@Component
public class AccessPolicy {

    public static final String UNKNOWN_PERMISSION = "UNKNOWN_PERMISSION";
    public static final String SCOPE_NOT_ALLOWED = "SCOPE_NOT_ALLOWED";
    public static final String PERMISSION_NOT_HELD = "PERMISSION_NOT_HELD";
    public static final String ROLE_EXCEEDS_YOUR_ACCESS = "ROLE_EXCEEDS_YOUR_ACCESS";

    private final PermissionRepository permissions;
    private final UserAccountRepository users;

    public AccessPolicy(PermissionRepository permissions, UserAccountRepository users) {
        this.permissions = permissions;
        this.users = users;
    }

    /** The permissions switched off for everyone. */
    @Transactional(readOnly = true)
    public Set<String> inactive() {
        return permissions.inactiveCodes();
    }

    @Transactional(readOnly = true)
    public EffectiveAccess of(UserAccount user) {
        return user.access(inactive());
    }

    /**
     * What a caller may give away: a Super Admin (as their token says, like the other Super Admin rules)
     * anything, others what their account holds now; nothing for an account that no longer exists.
     */
    @Transactional(readOnly = true)
    public Giver giver(AccessViews.Caller caller) {
        EffectiveAccess access =
                users.findById(caller.userId()).map(this::of).orElseGet(() -> new EffectiveAccess(Map.of()));
        return new Giver(caller.isSuperAdmin(), access);
    }

    /** Someone giving access: a Super Admin may give anything, others only what they hold. */
    public record Giver(boolean superAdmin, EffectiveAccess access) {

        boolean mayGive(String permission, String scope) {
            return superAdmin || access.covers(permission, scope);
        }
    }

    /**
     * Checks the permissions of a role being created or edited. Only what is new or wider than before is
     * checked against the caller's own access, so editing a role that already holds more than the caller
     * leaves those permissions alone.
     */
    public void checkRoleGrants(Giver giver, Map<String, String> wanted, Map<String, String> before) {
        List<ApiFieldError> problems = new ArrayList<>();
        wanted.forEach((permission, scope) -> {
            checkCatalog(permission, scope, problems);
            if (!Objects.equals(before.get(permission), scope) && !giver.mayGive(permission, scope)) {
                problems.add(notHeld(permission));
            }
        });
        throwIf(problems);
    }

    /** Checks a user's new exceptions. A DENY is always allowed; a new or changed GRANT must be held. */
    public void checkOverrides(
            Giver giver, Map<String, PermissionOverride> wanted, Map<String, PermissionOverride> before) {
        List<ApiFieldError> problems = new ArrayList<>();
        wanted.forEach((permission, o) -> {
            checkCatalog(permission, o.getScope(), problems);
            if (o.getEffect() == PermissionOverride.Effect.GRANT
                    && !o.sameAs(before.get(permission))
                    && !giver.mayGive(permission, o.getScope())) {
                problems.add(notHeld(permission));
            }
        });
        throwIf(problems);
    }

    /** Roles given to a user must not reach further than the giver. */
    public void checkRolesToGive(Giver giver, Collection<Role> roles) {
        if (giver.superAdmin()) {
            return;
        }
        for (Role role : roles) {
            boolean covered =
                    role.getGrants().entrySet().stream().allMatch(g -> giver.mayGive(g.getKey(), g.getValue()));
            if (!covered) {
                throw new BusinessRuleException(
                        ROLE_EXCEEDS_YOUR_ACCESS,
                        "The role " + role.getName() + " has permissions you do not have, so you cannot give it");
            }
        }
    }

    private static void checkCatalog(String permission, String scope, List<ApiFieldError> problems) {
        PermissionCatalog.find(permission)
                .ifPresentOrElse(
                        p -> {
                            if (Role.OWN.equals(scope) && !p.ownScope()) {
                                problems.add(new ApiFieldError(
                                        permission,
                                        SCOPE_NOT_ALLOWED,
                                        "This permission cannot be limited to own records"));
                            } else if (!Role.ALL.equals(scope) && !Role.OWN.equals(scope)) {
                                problems.add(
                                        new ApiFieldError(permission, SCOPE_NOT_ALLOWED, "Scope must be ALL or OWN"));
                            }
                        },
                        () -> problems.add(
                                new ApiFieldError(permission, UNKNOWN_PERMISSION, "MailPilot has no such permission")));
    }

    private static ApiFieldError notHeld(String permission) {
        return new ApiFieldError(permission, PERMISSION_NOT_HELD, "You can only give permissions you have yourself");
    }

    private static void throwIf(List<ApiFieldError> problems) {
        if (problems.isEmpty()) {
            return;
        }
        String code = problems.getFirst().code(); // each entry in details carries its own
        String message =
                switch (code) {
                    case PERMISSION_NOT_HELD -> "You can only give permissions you have yourself";
                    case SCOPE_NOT_ALLOWED -> "One of the scopes is not allowed for its permission";
                    default -> "Some of the permissions are not valid";
                };
        throw new BusinessRuleException(code, message, problems);
    }
}
