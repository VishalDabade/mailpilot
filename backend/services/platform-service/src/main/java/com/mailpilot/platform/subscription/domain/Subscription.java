package com.mailpilot.platform.subscription.domain;

import com.mailpilot.common.tenant.TenantAuditedEntity;
import com.mailpilot.platform.plan.domain.Plan;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/** A tenant's plan over time (module 5.1). At most one open (non-terminal) subscription per tenant. */
@Entity
@Table(name = "subscription")
public class Subscription extends TenantAuditedEntity {

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private Plan plan;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private SubscriptionStatus status;

    @Column(name = "current_period_start", nullable = false)
    private Instant currentPeriodStart;

    @Column(name = "current_period_end", nullable = false)
    private Instant currentPeriodEnd;

    @Column(name = "cancel_at_period_end", nullable = false)
    private boolean cancelAtPeriodEnd;

    @Column(name = "auto_renew", nullable = false)
    private boolean autoRenew;

    protected Subscription() {}

    /** Operator moves the company to another plan (no payment yet: Billing track). */
    public void changePlan(Plan to, Instant now, Instant periodEnd) {
        this.plan = to;
        this.status = Plan.TRIAL.equals(to.getTier()) ? SubscriptionStatus.TRIALING : SubscriptionStatus.ACTIVE;
        this.currentPeriodStart = now;
        this.currentPeriodEnd = periodEnd;
    }

    public void extendTo(Instant periodEnd) {
        this.currentPeriodEnd = periodEnd;
    }

    public static Subscription trial(Plan plan, Instant start, Instant end) {
        Subscription s = new Subscription();
        s.plan = plan;
        s.status = SubscriptionStatus.TRIALING;
        s.currentPeriodStart = start;
        s.currentPeriodEnd = end;
        return s;
    }

    public Plan getPlan() {
        return plan;
    }

    public SubscriptionStatus getStatus() {
        return status;
    }

    public Instant getCurrentPeriodStart() {
        return currentPeriodStart;
    }

    public Instant getCurrentPeriodEnd() {
        return currentPeriodEnd;
    }

    public boolean isCancelAtPeriodEnd() {
        return cancelAtPeriodEnd;
    }

    public boolean isAutoRenew() {
        return autoRenew;
    }
}
