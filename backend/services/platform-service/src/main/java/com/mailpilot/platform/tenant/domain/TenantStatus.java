package com.mailpilot.platform.tenant.domain;

/** Tenant lifecycle (plan 11.5). */
public enum TenantStatus {
    PENDING,
    TRIAL,
    ACTIVE,
    PAST_DUE,
    SUSPENDED,
    SENDING_SUSPENDED,
    CLOSED
}
