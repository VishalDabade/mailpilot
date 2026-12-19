package com.mailpilot.identity.account.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The default roles (project_plan.md section 10). Each is a rule over the catalog, so a default role
 * gets the permissions of new features as later steps add them. Super Admin, Admin and Viewer grant every
 * permission for all records; Manager and Campaign manager work on their own records only (OWN) wherever the
 * catalog allows it, so a new user sees only what they made. Seeing everyone's records is given by a role or a
 * user's own permissions with the ALL scope, never by a role's name.
 */
public final class RoleTemplates {

    public static final String SUPER_ADMIN = "SUPER_ADMIN";
    public static final String ADMIN = "ADMIN";
    public static final String MANAGER = "MANAGER";
    public static final String CAMPAIGN_MANAGER = "CAMPAIGN_MANAGER";
    public static final String VIEWER = "VIEWER";

    public record Template(
            String code,
            String name,
            String description,
            boolean ownRecords,
            Predicate<PermissionCatalog.Permission> grants) {

        /** Permission → scope for the catalog of this version: OWN where allowed for own-records roles. */
        public Map<String, String> permissions() {
            Map<String, String> granted = new LinkedHashMap<>();
            PermissionCatalog.ALL.stream()
                    .filter(grants)
                    .forEach(p -> granted.put(p.code(), ownRecords && p.ownScope() ? Role.OWN : Role.ALL));
            return granted;
        }
    }

    private static final Set<String> MANAGED_MODULES = Set.of(
            "dashboard", "audience", "campaign", "design", "automation", "growth", "analytics", "deliverability");

    private static final Set<String> CONTENT_MODULES = Set.of("dashboard", "campaign", "design");

    /** Everyone may see the company profile. */
    private static final String COMPANY_VIEW = "settings.company.view";

    private static final Set<String> ADMIN_ONLY_MODULES = Set.of("access", "audit", "system");

    public static final List<Template> ALL = List.of(
            new Template(
                    SUPER_ADMIN,
                    "Super Admin",
                    "Every permission. At least one active Super Admin always exists",
                    false,
                    p -> true),
            new Template(ADMIN, "Admin", "Everything except system administration", false, p -> !p.module()
                    .equals("system")),
            new Template(
                    MANAGER,
                    "Manager",
                    "Runs the marketing work: audience, campaigns, content, automation, growth, analytics and"
                            + " deliverability, on their own records",
                    true,
                    // no audit log: it shows everyone's actions, and a Manager sees only their own records
                    p -> (MANAGED_MODULES.contains(p.module()) && !p.code().equals("audience.contact.assign"))
                            || p.code().equals(COMPANY_VIEW)),
            new Template(
                    CAMPAIGN_MANAGER,
                    "Campaign manager",
                    "Builds and sends campaigns; adds and edits contacts but cannot delete or export them. Own"
                            + " records only",
                    true,
                    p -> CONTENT_MODULES.contains(p.module())
                            || p.code().equals(COMPANY_VIEW)
                            || p.code().equals("analytics.report.view")
                            || p.code().equals("analytics.report.export")
                            || (p.module().equals("audience")
                                    && Set.of("view", "create", "update").contains(p.action()))),
            new Template(
                    VIEWER,
                    "Viewer",
                    "Can look at everything outside administration, change nothing",
                    false,
                    p -> p.action().equals("view") && !ADMIN_ONLY_MODULES.contains(p.module())));

    private RoleTemplates() {}
}
