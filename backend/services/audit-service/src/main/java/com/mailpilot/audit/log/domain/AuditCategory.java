package com.mailpilot.audit.log.domain;

import java.util.List;

/**
 * How the audit log groups actions (module 36.2): people and their accounts, permission changes,
 * security, configuration, subscription, company status. Decided when the record is stored; the first
 * matching rule wins, so specific actions are listed before their general prefix.
 */
public enum AuditCategory {
    PEOPLE,
    PERMISSIONS,
    SECURITY,
    CONFIGURATION,
    SUBSCRIPTION,
    COMPANY,
    OTHER;

    private record Rule(String prefix, AuditCategory category) {}

    private static final List<Rule> RULES = List.of(
            new Rule("identity.user.roles_changed", PERMISSIONS),
            new Rule("identity.platform_user.role_changed", PERMISSIONS),
            new Rule("identity.role.", PERMISSIONS),
            new Rule("identity.team.", PERMISSIONS),
            new Rule("identity.user.", PEOPLE),
            new Rule("identity.platform_user.", PEOPLE),
            new Rule("identity.mfa.", SECURITY),
            new Rule("identity.security_policy.", SECURITY),
            new Rule("identity.apikey.", SECURITY),
            new Rule("identity.session.", SECURITY),
            new Rule("platform.organization.", CONFIGURATION),
            new Rule("platform.workspace.", CONFIGURATION),
            new Rule("platform.settings.", CONFIGURATION),
            new Rule("platform.company_settings.", CONFIGURATION),
            new Rule("platform.subscription.", SUBSCRIPTION),
            new Rule("platform.plan.", SUBSCRIPTION),
            new Rule("platform.tenant.", COMPANY));

    public static AuditCategory of(String action) {
        if (action != null) {
            for (Rule r : RULES) {
                if (action.equals(r.prefix()) || action.startsWith(r.prefix())) {
                    return r.category();
                }
            }
        }
        return OTHER;
    }
}
