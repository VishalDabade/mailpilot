package com.mailpilot.platform.plan.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** One limit of a plan. HARD blocks the action; SOFT only warns (module 5.6). */
@Embeddable
public class PlanLimit {

    public enum Enforcement {
        HARD,
        SOFT
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "metric", nullable = false)
    private PlanMetric metric;

    @Column(name = "limit_value", nullable = false)
    private long limitValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "enforcement", nullable = false)
    private Enforcement enforcement;

    protected PlanLimit() {}

    public PlanLimit(PlanMetric metric, long limitValue, Enforcement enforcement) {
        this.metric = metric;
        this.limitValue = limitValue;
        this.enforcement = enforcement;
    }

    public PlanMetric getMetric() {
        return metric;
    }

    public long getLimitValue() {
        return limitValue;
    }

    public Enforcement getEnforcement() {
        return enforcement;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PlanLimit other
                && metric == other.metric
                && limitValue == other.limitValue
                && enforcement == other.enforcement;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(metric, limitValue, enforcement);
    }
}
