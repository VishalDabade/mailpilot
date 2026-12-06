package com.mailpilot.identity.access.application;

import static com.mailpilot.identity.access.application.PermissionCatalog.AUDIENCE;
import static com.mailpilot.identity.access.application.PermissionCatalog.CAMPAIGNS;
import static com.mailpilot.identity.access.application.PermissionCatalog.ENGAGEMENT;
import static com.mailpilot.identity.access.application.PermissionCatalog.PLATFORM;
import static com.mailpilot.identity.access.application.PermissionCatalog.TENANT;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Default roles of plan 21.1 (tenant templates) and the platform operator roles. Kept in code and
 * synchronised into the {@code role} table at start-up, so a release can change them in one place.
 */
public final class SystemRoles {

    public static final String TENANT_OWNER = "TENANT_OWNER";
    public static final String TENANT_ADMIN = "TENANT_ADMIN";
    public static final String MARKETING_MANAGER = "MARKETING_MANAGER";
    public static final String CAMPAIGN_MANAGER = "CAMPAIGN_MANAGER";
    public static final String CONTENT_DESIGNER = "CONTENT_DESIGNER";
    public static final String ANALYST = "ANALYST";
    public static final String VIEWER = "VIEWER";
    public static final String PLATFORM_SUPER_ADMIN = "PLATFORM_SUPER_ADMIN";
    public static final String PLATFORM_OPERATOR = "PLATFORM_OPERATOR";
    public static final String PLATFORM_FINANCE = "PLATFORM_FINANCE";

    /** A system role: code, display name, description, permissions (granted with scope ALL). */
    public record Definition(String code, String name, String description, Set<String> permissions, boolean platform) {}

    private static final Set<String> MARKETING_VIEWS = views(Stream.of(
                    AUDIENCE,
                    CAMPAIGNS,
                    ENGAGEMENT,
                    List.of(
                            "domain.view",
                            "sending.view",
                            "deliverability.view",
                            "analytics.view",
                            "workspace.view",
                            "org.view",
                            "settings.view",
                            "transactional.view"))
            .flatMap(List::stream));

    public static final List<Definition> ALL = List.of(
            tenant(
                    TENANT_OWNER,
                    "Owner",
                    "Everything in the company, including billing, security and ownership.",
                    TENANT),
            tenant(TENANT_ADMIN, "Admin", "Everything except transferring ownership and closing the account.", TENANT),
            tenant(
                    MARKETING_MANAGER,
                    "Marketing manager",
                    "Audience, campaigns including approval and sending, templates, analytics and inbox.",
                    union(
                            AUDIENCE,
                            CAMPAIGNS,
                            ENGAGEMENT,
                            MARKETING_VIEWS,
                            List.of("report.export", "domain.view", "sender.manage"))),
            tenant(
                    CAMPAIGN_MANAGER,
                    "Campaign manager",
                    "Creates, schedules and sends campaigns and templates; views the audience and analytics.",
                    union(
                            MARKETING_VIEWS,
                            List.of(
                                    "campaign.create",
                                    "campaign.edit",
                                    "campaign.schedule",
                                    "campaign.send",
                                    "template.create",
                                    "template.edit",
                                    "asset.manage",
                                    "report.export"))),
            tenant(
                    CONTENT_DESIGNER,
                    "Content designer",
                    "Templates, content blocks, assets and campaign content.",
                    union(List.of(
                            "campaign.view",
                            "campaign.edit",
                            "template.view",
                            "template.create",
                            "template.edit",
                            "template.publish",
                            "asset.view",
                            "asset.manage",
                            "workspace.view"))),
            tenant(
                    ANALYST,
                    "Analyst",
                    "Analytics and reports; read-only elsewhere.",
                    union(MARKETING_VIEWS, List.of("report.export"))),
            tenant(VIEWER, "Viewer", "Read-only access to marketing data.", MARKETING_VIEWS),
            platform(
                    PLATFORM_SUPER_ADMIN,
                    "Platform super admin",
                    "Full control of the MailPilot platform.",
                    Set.copyOf(PLATFORM)),
            platform(
                    PLATFORM_OPERATOR,
                    "Platform operator",
                    "Tenants, plans, sending and support access.",
                    union(List.of(
                            "platform.tenant.view",
                            "platform.tenant.manage",
                            "platform.plan.manage",
                            "platform.risk.manage",
                            "platform.delivery.manage",
                            "platform.support.access",
                            "platform.audit.view"))),
            platform(
                    PLATFORM_FINANCE,
                    "Platform finance",
                    "Revenue, invoices, refunds and reconciliation.",
                    union(List.of("platform.tenant.view", "platform.finance.view", "platform.finance.manage"))));

    private SystemRoles() {}

    /** Display order of built-in roles: most to least powerful. */
    public static int order(String code) {
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).code().equals(code)) {
                return i;
            }
        }
        return ALL.size();
    }

    private static Definition tenant(String code, String name, String description, Set<String> permissions) {
        if (!TENANT.containsAll(permissions)) {
            throw new IllegalStateException(code + " grants permissions outside the tenant catalogue");
        }
        return new Definition(code, name, description, Set.copyOf(permissions), false);
    }

    private static Definition platform(String code, String name, String description, Set<String> permissions) {
        if (!PLATFORM.containsAll(permissions)) {
            throw new IllegalStateException(code + " grants non-platform permissions");
        }
        return new Definition(code, name, description, permissions, true);
    }

    private static Set<String> views(Stream<String> codes) {
        Predicate<String> view = c -> c.endsWith(".view");
        return codes.filter(view).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    @SafeVarargs
    private static Set<String> union(java.util.Collection<String>... parts) {
        Set<String> all = new LinkedHashSet<>();
        for (java.util.Collection<String> p : parts) {
            all.addAll(p);
        }
        return all;
    }
}
