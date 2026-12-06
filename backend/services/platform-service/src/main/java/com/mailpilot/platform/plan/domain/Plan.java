package com.mailpilot.platform.plan.domain;

import com.mailpilot.common.tenant.AuditedEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** A plan offered to tenants (module 1.3). Platform data, not tenant-owned. */
@Entity
@Table(name = "plan")
public class Plan extends AuditedEntity {

    public static final String TRIAL = "TRIAL";
    public static final String ACTIVE = "ACTIVE";
    public static final String ARCHIVED = "ARCHIVED";

    @Column(name = "code", nullable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "tier", nullable = false)
    private String tier;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "billing_interval")
    private String billingInterval;

    @Column(name = "price", nullable = false)
    private BigDecimal price;

    @Column(name = "currency", nullable = false, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "trial_length_value")
    private Integer trialLengthDays;

    @Column(name = "public", nullable = false)
    private boolean publicPlan;

    @Column(name = "description")
    private String description;

    /** Feature entitlements (module 1.3 / 5.6): feature code → on/off. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_feature", joinColumns = @JoinColumn(name = "plan_id"))
    @MapKeyColumn(name = "feature_code")
    @Column(name = "enabled", nullable = false)
    private Map<String, Boolean> features = new HashMap<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_limit", joinColumns = @JoinColumn(name = "plan_id"))
    private Set<PlanLimit> limits = new HashSet<>();

    protected Plan() {}

    /** What an operator can change on a plan; the code is fixed once created. */
    public record Terms(
            String name,
            String description,
            String tier,
            String billingInterval,
            BigDecimal price,
            String currency,
            Integer trialLengthDays,
            boolean publicPlan,
            Set<PlanLimit> limits,
            Map<String, Boolean> features) {}

    public static Plan create(String code, Terms terms) {
        Plan p = new Plan();
        p.code = code;
        p.status = ACTIVE;
        p.update(terms);
        return p;
    }

    public void update(Terms t) {
        this.name = t.name().strip();
        this.description = t.description() == null || t.description().isBlank()
                ? null
                : t.description().strip();
        this.tier = t.tier();
        this.billingInterval = t.billingInterval();
        this.price = t.price();
        this.currency = t.currency();
        this.trialLengthDays = t.trialLengthDays();
        this.publicPlan = t.publicPlan();
        // Touch the collections only when they change: Hibernate rewrites them on any change.
        if (!this.limits.equals(t.limits())) {
            this.limits.retainAll(t.limits());
            this.limits.addAll(t.limits());
        }
        if (!this.features.equals(t.features())) {
            this.features.keySet().retainAll(t.features().keySet());
            this.features.putAll(t.features());
        }
    }

    /** Archived plans are not offered to new companies; companies already on them keep them. */
    public void archive() {
        this.status = ARCHIVED;
    }

    public void restore() {
        this.status = ACTIVE;
    }

    public String getDescription() {
        return description;
    }

    public Map<String, Boolean> getFeatures() {
        return Map.copyOf(features);
    }

    public Optional<PlanLimit> limit(PlanMetric metric) {
        return limits.stream().filter(l -> l.getMetric() == metric).findFirst();
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getTier() {
        return tier;
    }

    public String getStatus() {
        return status;
    }

    public String getBillingInterval() {
        return billingInterval;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getTrialLengthDays() {
        return trialLengthDays;
    }

    public boolean isPublicPlan() {
        return publicPlan;
    }

    public Set<PlanLimit> getLimits() {
        return Set.copyOf(limits);
    }
}
