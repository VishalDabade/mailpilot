package com.mailpilot.platform.plan.domain;

/** Metered limits of a plan (plan 11.5 {@code plan_limit.metric}). */
public enum PlanMetric {
    CONTACTS,
    EMAILS_PER_CYCLE,
    USERS,
    WORKSPACES,
    STORAGE_BYTES,
    API_CALLS,
    AUTOMATIONS,
    DOMAINS;

    /** Counted per billing period (reset each cycle); the others are current totals. */
    public boolean perCycle() {
        return this == EMAILS_PER_CYCLE || this == API_CALLS;
    }
}
