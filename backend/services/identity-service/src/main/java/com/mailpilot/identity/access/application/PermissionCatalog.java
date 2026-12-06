package com.mailpilot.identity.access.application;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Permission codes of Release 1 (plan 21.1), {@code module.resource.action}. Later phases append their
 * areas (forms, automation, CRM, channels, AI). {@code platform.*} codes are only ever granted to
 * platform users.
 */
public final class PermissionCatalog {

    public static final List<String> ORGANISATION = List.of(
            "org.view",
            "org.manage",
            "workspace.view",
            "workspace.manage",
            "settings.view",
            "settings.manage",
            "brand.manage");
    public static final List<String> ACCESS = List.of(
            "user.view",
            "user.manage",
            "role.view",
            "role.manage",
            "team.view",
            "team.manage",
            "security.view",
            "security.manage",
            "apikey.manage");
    public static final List<String> BILLING = List.of("billing.view", "billing.manage", "usage.view");
    public static final List<String> AUDIENCE = concat(
            List.of(
                    "contact.view",
                    "contact.create",
                    "contact.edit",
                    "contact.delete",
                    "contact.import",
                    "contact.export",
                    "contact.manage"),
            crud("group"),
            crud("list"),
            crud("tag"),
            crud("segment"),
            crud("distribution"),
            List.of("consent.view", "consent.manage", "suppression.view", "suppression.manage", "privacy.manage"));
    public static final List<String> CAMPAIGNS = List.of(
            "campaign.view",
            "campaign.create",
            "campaign.edit",
            "campaign.delete",
            "campaign.approve",
            "campaign.schedule",
            "campaign.send",
            "template.view",
            "template.create",
            "template.edit",
            "template.delete",
            "template.publish",
            "asset.view",
            "asset.manage");
    public static final List<String> DELIVERY = List.of(
            "domain.view",
            "domain.manage",
            "sender.manage",
            "sending.view",
            "deliverability.view",
            "transactional.view",
            "transactional.manage",
            "transactional.send");
    public static final List<String> ENGAGEMENT = List.of("inbox.view", "inbox.reply", "inbox.assign", "inbox.manage");
    public static final List<String> INSIGHTS =
            List.of("analytics.view", "report.export", "report.manage", "audit.view");
    public static final List<String> PLATFORM = List.of(
            "platform.tenant.view",
            "platform.tenant.manage",
            "platform.plan.manage",
            "platform.user.manage",
            "platform.config.manage",
            "platform.finance.view",
            "platform.finance.manage",
            "platform.risk.manage",
            "platform.delivery.manage",
            "platform.support.access",
            "platform.audit.view");

    /** Every permission a tenant role may hold. */
    public static final Set<String> TENANT = Collections.unmodifiableSet(new LinkedHashSet<>(
            concat(ORGANISATION, ACCESS, BILLING, AUDIENCE, CAMPAIGNS, DELIVERY, ENGAGEMENT, INSIGHTS)));

    /** Tenant permissions grouped for the roles screen, in display order. */
    public static final Map<String, List<String>> TENANT_GROUPS = groups();

    private PermissionCatalog() {}

    private static Map<String, List<String>> groups() {
        Map<String, List<String>> g = new LinkedHashMap<>();
        g.put("Organisation", ORGANISATION);
        g.put("Users and security", ACCESS);
        g.put("Billing", BILLING);
        g.put("Audience", AUDIENCE);
        g.put("Campaigns and content", CAMPAIGNS);
        g.put("Sending", DELIVERY);
        g.put("Inbox", ENGAGEMENT);
        g.put("Insights", INSIGHTS);
        return Collections.unmodifiableMap(g);
    }

    public static boolean isTenantPermission(String code) {
        return TENANT.contains(code);
    }

    public static boolean isPlatformPermission(String code) {
        return PLATFORM.contains(code);
    }

    private static List<String> crud(String resource) {
        return Stream.of("view", "create", "edit", "delete")
                .map(a -> resource + "." + a)
                .toList();
    }

    @SafeVarargs
    private static List<String> concat(List<String>... lists) {
        List<String> all = new ArrayList<>();
        for (List<String> l : lists) {
            all.addAll(l);
        }
        return List.copyOf(all);
    }
}
