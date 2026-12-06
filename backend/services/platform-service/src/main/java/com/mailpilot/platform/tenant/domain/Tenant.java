package com.mailpilot.platform.tenant.domain;

import com.mailpilot.common.tenant.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A subscribing company: the billing and isolation boundary. A platform table (not tenant-filtered);
 * tenant users only ever read their own row, looked up by the tenant id from their token.
 */
@Entity
@Table(name = "tenant")
public class Tenant extends AuditedEntity {

    @Column(name = "code", nullable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TenantStatus status;

    @Column(name = "region", nullable = false)
    private String region = "in";

    @Column(name = "risk_level", nullable = false)
    private String riskLevel = "NORMAL";

    @Column(name = "probation", nullable = false)
    private boolean probation = true;

    @Column(name = "trial_ends_at")
    private Instant trialEndsAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "status_reason")
    private String statusReason;

    @Column(name = "status_changed_at")
    private Instant statusChangedAt;

    protected Tenant() {}

    /** A new company on a trial; new tenants start on probation (module 1.7 sending limits). */
    public static Tenant trial(UUID id, String code, String name, Instant trialEndsAt) {
        Tenant t = new Tenant(id);
        t.code = code;
        t.name = name;
        t.status = TenantStatus.TRIAL;
        t.trialEndsAt = trialEndsAt;
        return t;
    }

    private Tenant(UUID id) {
        super(id);
    }

    /** Operator stops the whole company: nobody signs in, nothing is sent. CLOSED companies stay closed. */
    public void suspend(String reason, Instant at) {
        if (status == TenantStatus.CLOSED) {
            throw new IllegalStateException("closed");
        }
        status = TenantStatus.SUSPENDED;
        statusReason = reason;
        statusChangedAt = at;
    }

    /** Lifts a suspension: back to TRIAL while the trial runs, else ACTIVE. */
    public void reactivate(boolean onTrial, Instant at) {
        if (status != TenantStatus.SUSPENDED) {
            throw new IllegalStateException("not suspended");
        }
        status = onTrial ? TenantStatus.TRIAL : TenantStatus.ACTIVE;
        statusReason = null;
        statusChangedAt = at;
    }

    /** Final: the company is deactivated (data export and deletion follow the 32.x workflow later). */
    public void close(String reason, Instant at) {
        status = TenantStatus.CLOSED;
        statusReason = reason;
        statusChangedAt = at;
        closedAt = at;
    }

    public void extendTrial(Instant until) {
        trialEndsAt = until;
    }

    /** A paid plan was assigned: the trial is over. */
    public void startPaid() {
        trialEndsAt = null;
        if (status == TenantStatus.TRIAL) {
            status = TenantStatus.ACTIVE;
        }
    }

    public String getStatusReason() {
        return statusReason;
    }

    public Instant getStatusChangedAt() {
        return statusChangedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public void rename(String name) {
        this.name = name;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public String getRegion() {
        return region;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    public boolean isProbation() {
        return probation;
    }

    public Instant getTrialEndsAt() {
        return trialEndsAt;
    }
}
