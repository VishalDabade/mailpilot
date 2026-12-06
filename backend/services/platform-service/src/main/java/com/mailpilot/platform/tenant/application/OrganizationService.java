package com.mailpilot.platform.tenant.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.platform.tenant.domain.OrganizationProfile;
import com.mailpilot.platform.tenant.domain.OrganizationProfileRepository;
import com.mailpilot.platform.tenant.domain.Tenant;
import com.mailpilot.platform.tenant.domain.TenantRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Organisation profile of the caller's tenant (module 2.1). */
@Service
public class OrganizationService {

    private final TenantRepository tenants;
    private final OrganizationProfileRepository profiles;
    private final AuditRecorder audit;

    public OrganizationService(TenantRepository tenants, OrganizationProfileRepository profiles, AuditRecorder audit) {
        this.tenants = tenants;
        this.profiles = profiles;
        this.audit = audit;
    }

    public record OrganizationView(
            UUID tenantId,
            String code,
            String status,
            Instant trialEndsAt,
            String displayName,
            String legalName,
            String industry,
            String website,
            String taxId,
            Long version) {}

    public record UpdateOrganization(
            String displayName, String legalName, String industry, String website, String taxId) {}

    @Transactional(readOnly = true)
    public OrganizationView get() {
        UUID tenantId = TenantContext.requireTenantId();
        return view(tenant(tenantId), profile(tenantId));
    }

    @Transactional
    public OrganizationView update(UpdateOrganization change) {
        UUID tenantId = TenantContext.requireTenantId();
        Tenant tenant = tenant(tenantId);
        OrganizationProfile profile = profile(tenantId);
        Map<String, Object> diff = new LinkedHashMap<>();
        track(diff, "displayName", profile.getDisplayName(), change.displayName());
        track(diff, "legalName", profile.getLegalName(), change.legalName());
        track(diff, "industry", profile.getIndustry(), change.industry());
        track(diff, "website", profile.getWebsite(), change.website());
        track(diff, "taxId", profile.getTaxId(), change.taxId());
        profile.update(change.displayName(), change.legalName(), change.industry(), change.website(), change.taxId());
        tenant.rename(change.displayName());
        if (!diff.isEmpty()) {
            audit.record("platform.organization.updated", "Organization", tenantId, diff);
        }
        profiles.flush();
        return view(tenant, profile);
    }

    private static void track(Map<String, Object> diff, String field, String before, String after) {
        if (!Objects.equals(before, after)) {
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("from", before);
            change.put("to", after);
            diff.put(field, change);
        }
    }

    private Tenant tenant(UUID id) {
        return tenants.findById(id).orElseThrow(() -> new NotFoundException("Organisation not found."));
    }

    private OrganizationProfile profile(UUID tenantId) {
        return profiles.findById(tenantId).orElseThrow(() -> new NotFoundException("Organisation not found."));
    }

    private static OrganizationView view(Tenant t, OrganizationProfile p) {
        return new OrganizationView(
                t.getId(),
                t.getCode(),
                t.getStatus().name(),
                t.getTrialEndsAt(),
                p.getDisplayName(),
                p.getLegalName(),
                p.getIndustry(),
                p.getWebsite(),
                p.getTaxId(),
                p.getVersion());
    }
}
