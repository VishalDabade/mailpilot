package com.mailpilot.platform.subscription.domain;

/** Plan 21.4: TRIALING → ACTIVE | EXPIRED; ACTIVE → PAST_DUE → GRACE → ACTIVE | EXPIRED; → CANCELLED. */
public enum SubscriptionStatus {
    TRIALING,
    ACTIVE,
    PAST_DUE,
    GRACE,
    CANCELLED,
    EXPIRED
}
