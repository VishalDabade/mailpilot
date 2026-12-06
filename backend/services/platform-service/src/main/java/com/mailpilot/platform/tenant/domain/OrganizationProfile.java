package com.mailpilot.platform.tenant.domain;

import com.mailpilot.common.tenant.AuditedEntity;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * Company details (module 2.1), one row per tenant keyed by the tenant id. Guarded by the SQL tenant
 * guard ({@code extra-tables}): every query names {@code tenant_id}.
 */
@Entity
@Table(name = "organization_profile")
@AttributeOverride(name = "id", column = @Column(name = "tenant_id", nullable = false, updatable = false))
public class OrganizationProfile extends AuditedEntity {

    @Column(name = "legal_name")
    private String legalName;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "industry")
    private String industry;

    @Column(name = "website")
    private String website;

    @Column(name = "tax_id")
    private String taxId;

    protected OrganizationProfile() {}

    public OrganizationProfile(UUID tenantId, String displayName) {
        super(tenantId);
        this.displayName = displayName;
    }

    public void update(String displayName, String legalName, String industry, String website, String taxId) {
        this.displayName = displayName;
        this.legalName = legalName;
        this.industry = industry;
        this.website = website;
        this.taxId = taxId;
    }

    public UUID getTenantId() {
        return getId();
    }

    public String getLegalName() {
        return legalName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getIndustry() {
        return industry;
    }

    public String getWebsite() {
        return website;
    }

    public String getTaxId() {
        return taxId;
    }
}
