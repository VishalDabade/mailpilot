package com.mailpilot.platform.provisioning.application;

import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.platform.PlatformEvents;
import com.mailpilot.platform.plan.domain.Plan;
import com.mailpilot.platform.plan.domain.PlanRepository;
import com.mailpilot.platform.subscription.application.EntitlementsPublisher;
import com.mailpilot.platform.subscription.domain.Subscription;
import com.mailpilot.platform.subscription.domain.SubscriptionRepository;
import com.mailpilot.platform.tenant.application.CompanySettingsService;
import com.mailpilot.platform.tenant.domain.OrganizationProfile;
import com.mailpilot.platform.tenant.domain.OrganizationProfileRepository;
import com.mailpilot.platform.tenant.domain.Tenant;
import com.mailpilot.platform.tenant.domain.TenantRepository;
import com.mailpilot.platform.workspace.application.WorkspaceService;
import com.mailpilot.platform.workspace.domain.Workspace;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates a new company (module 1.2 provisioning): tenant on a trial, organisation profile, default
 * workspace and trial subscription, then announces {@code TenantProvisioned} so identity-service makes
 * the signing-up user its Owner. Idempotent: an existing tenant id is left as it is.
 */
@Service
public class TenantProvisioningService {

    private static final Logger log = LoggerFactory.getLogger(TenantProvisioningService.class);
    private static final String BASE36 = "0123456789abcdefghijklmnopqrstuvwxyz";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TenantRepository tenants;
    private final OrganizationProfileRepository profiles;
    private final PlanRepository plans;
    private final SubscriptionRepository subscriptions;
    private final WorkspaceService workspaces;
    private final OutboxEventPublisher events;
    private final Clock clock;
    private final EntitlementsPublisher entitlements;
    private final CompanySettingsService companySettings;

    public TenantProvisioningService(
            TenantRepository tenants,
            OrganizationProfileRepository profiles,
            PlanRepository plans,
            SubscriptionRepository subscriptions,
            WorkspaceService workspaces,
            OutboxEventPublisher events,
            Clock clock,
            EntitlementsPublisher entitlements,
            CompanySettingsService companySettings) {
        this.companySettings = companySettings;
        this.entitlements = entitlements;
        this.tenants = tenants;
        this.profiles = profiles;
        this.plans = plans;
        this.subscriptions = subscriptions;
        this.workspaces = workspaces;
        this.events = events;
        this.clock = clock;
    }

    public record SignupRequest(
            UUID tenantId,
            String companyName,
            UUID ownerUserId,
            UUID defaultWorkspaceId,
            String timeZone,
            String locale) {}

    /** Must run with {@link TenantContext} bound to {@code request.tenantId()}. Returns false if it already existed. */
    @Transactional
    public boolean provision(SignupRequest request) {
        UUID tenantId = request.tenantId();
        if (!Objects.equals(TenantContext.tenantId().orElse(null), tenantId)) {
            throw new IllegalStateException("Provisioning must run in the new tenant's context");
        }
        if (tenants.existsById(tenantId)) {
            log.info("Tenant {} already provisioned; nothing to do", tenantId);
            return false;
        }
        Plan trial = plans.findByCode(Plan.TRIAL).orElseThrow(() -> new IllegalStateException("TRIAL plan missing"));
        Instant now = clock.instant();
        Instant trialEnds =
                now.plus(Duration.ofDays(trial.getTrialLengthDays() == null ? 14 : trial.getTrialLengthDays()));
        String name = request.companyName().strip();

        Tenant tenant = tenants.saveAndFlush(Tenant.trial(tenantId, uniqueCode(name), name, trialEnds));
        profiles.save(new OrganizationProfile(tenantId, name));
        Workspace workspace = workspaces.createDefault(
                request.defaultWorkspaceId() == null ? UuidV7.next() : request.defaultWorkspaceId(),
                validZone(request.timeZone()),
                request.locale() == null || request.locale().isBlank() ? "en" : request.locale());
        Subscription subscription = subscriptions.save(Subscription.trial(trial, now, trialEnds));
        companySettings.createDefaults(workspace.getTimeZone(), workspace.getLocale());

        Map<String, Object> payload = new HashMap<>();
        payload.put("tenantId", tenantId);
        payload.put("code", tenant.getCode());
        payload.put("status", tenant.getStatus().name());
        payload.put("ownerUserId", request.ownerUserId());
        payload.put("defaultWorkspaceId", workspace.getId());
        payload.put("trialEndsAt", trialEnds.toString());
        events.publish(PlatformEvents.TENANT_PROVISIONED, 1, "Tenant", tenantId, payload);
        entitlements.publish(subscription);
        log.info("Tenant {} provisioned ({}) on {}", tenantId, tenant.getCode(), Plan.TRIAL);
        return true;
    }

    private String uniqueCode(String companyName) {
        String base = slug(companyName);
        String code;
        do {
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(BASE36.charAt(RANDOM.nextInt(BASE36.length())));
            }
            code = base + "-" + suffix;
        } while (tenants.existsByCode(code));
        return code;
    }

    static String slug(String name) {
        String s = WorkspaceSlug.of(name);
        return s.length() > 40 ? s.substring(0, 40).replaceAll("-$", "") : s;
    }

    private static String validZone(String zone) {
        try {
            return zone == null || zone.isBlank() ? "UTC" : ZoneId.of(zone).getId();
        } catch (RuntimeException e) {
            return "UTC";
        }
    }
}
