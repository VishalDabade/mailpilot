package com.mailpilot.identity.account.domain;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What a user may do, as it goes into the access token: the union of their roles (ALL beats OWN), then
 * their exceptions (a GRANT sets the scope, a DENY removes the permission whatever the roles say), then
 * every INACTIVE permission removed.
 *
 * @param grants permission → ALL or OWN, sorted
 */
public record EffectiveAccess(Map<String, String> grants) {

    public EffectiveAccess {
        grants = Collections.unmodifiableMap(new TreeMap<>(grants));
    }

    public static EffectiveAccess of(
            Collection<Role> roles, Map<String, PermissionOverride> overrides, Set<String> inactive) {
        Map<String, String> grants = new TreeMap<>();
        for (Role role : roles) {
            role.getGrants().forEach((permission, scope) -> grants.merge(permission, scope, EffectiveAccess::wider));
        }
        overrides.forEach((permission, o) -> {
            if (o.getEffect() == PermissionOverride.Effect.GRANT) {
                grants.put(permission, o.getScope());
            } else {
                grants.remove(permission);
            }
        });
        grants.keySet().removeAll(inactive);
        return new EffectiveAccess(grants);
    }

    private static String wider(String a, String b) {
        return Role.ALL.equals(a) || Role.ALL.equals(b) ? Role.ALL : Role.OWN;
    }

    /** The token's {@code perms} claim. */
    public Set<String> permissions() {
        return Collections.unmodifiableSet(new TreeSet<>(grants.keySet()));
    }

    /** The token's {@code perm_scopes} claim: {@code permission@OWN} for every permission limited to own records. */
    public Set<String> permissionScopes() {
        Set<String> scopes = new TreeSet<>();
        grants.forEach((permission, scope) -> {
            if (Role.OWN.equals(scope)) {
                scopes.add(permission + "@" + Role.OWN);
            }
        });
        return Collections.unmodifiableSet(scopes);
    }

    public boolean holds(String permission) {
        return grants.containsKey(permission);
    }

    /** Whether this covers {@code scope} of {@code permission}: ALL covers OWN, not the other way round. */
    public boolean covers(String permission, String scope) {
        String held = grants.get(permission);
        return held != null && (Role.ALL.equals(held) || held.equals(scope));
    }
}
