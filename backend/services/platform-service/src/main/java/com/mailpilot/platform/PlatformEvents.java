package com.mailpilot.platform;

/**
 * Event contracts of platform-service (plan 21.2). Payloads carry ids and minimal data; changes are
 * additive, a breaking change publishes a new version.
 */
public final class PlatformEvents {

    /** Consumed. From identity-service: {@code {tenantId, companyName, ownerUserId, timeZone, locale}}. */
    public static final String TENANT_SIGNUP_REQUESTED = "TenantSignupRequested";

    /** {@code {tenantId, code, status, ownerUserId, defaultWorkspaceId, trialEndsAt}}. */
    public static final String TENANT_PROVISIONED = "TenantProvisioned";

    /** {@code {workspaceId, name, status: ACTIVE|DELETED}}; identity keeps the {@code ws} claim current with it. */
    public static final String WORKSPACE_CHANGED = "WorkspaceChanged";

    /**
     * {@code {tenantId, code, status, reason}} after an operator suspends, reactivates or closes a company;
     * identity-service blocks or allows sign-in with it.
     */
    public static final String TENANT_STATUS_CHANGED = "TenantStatusChanged";

    /** {@code {tenantId, planCode, status, currentPeriodEnd, change: PLAN_CHANGED|TRIAL_EXTENDED}}. */
    public static final String SUBSCRIPTION_CHANGED = "SubscriptionChanged";

    /**
     * {@code {tenantId, planCode, status, currentPeriodStart, currentPeriodEnd, limits: {METRIC: {limit,
     * enforcement}}, features: [code]}}: what the company may use. Published at provisioning, on plan
     * change, trial extension and when an operator edits the plan. Services that enforce their own
     * limits (identity: users) and add plan features to tokens keep a copy.
     */
    public static final String ENTITLEMENTS_CHANGED = "EntitlementsChanged";

    /** Consumed. {@code {metric, value}}: the current total of a stock metric owned by another service. */
    public static final String USAGE_REPORTED = "UsageReported";

    /**
     * {@code {tenantId, timeZone, locale, currency, dateFormat, defaultSenderName, defaultSenderEmail,
     * defaultReplyTo, footerText, postalAddress, complianceEmail, brandColor}}: a company changed its
     * settings (module 2.3). For campaign defaults and email footers (Stages E, F).
     */
    public static final String COMPANY_SETTINGS_CHANGED = "CompanySettingsChanged";

    private PlatformEvents() {}
}
