package com.mailpilot.identity;

/** Event contracts published by identity-service (plan 21.2). */
public final class IdentityEvents {

    /** {@code {tenantId, companyName, ownerUserId, timeZone, locale}}; published in the new tenant's context. */
    public static final String TENANT_SIGNUP_REQUESTED = "TenantSignupRequested";

    /**
     * {@code {userId, email, name, verifyUrl, expiresAt, locale}} for notification-service. The link
     * carries the single-use token; the outbox row is purged after delivery and only the hash is kept.
     */
    public static final String EMAIL_VERIFICATION_REQUESTED = "EmailVerificationRequested";

    /** {@code {userId, email, name, inviterName, acceptUrl, expiresAt}}: notification-service emails the invitation. */
    public static final String USER_INVITED = "UserInvited";

    /** {@code {userId, email, name, resetUrl, expiresAt}}: notification-service emails the reset link. */
    public static final String PASSWORD_RESET_REQUESTED = "PasswordResetRequested";

    /** {@code {userId, status}} after activation or deactivation (gateway cache, audit). */
    public static final String USER_STATUS_CHANGED = "UserStatusChanged";

    /** {@code {userId}} after a person finished authenticator-app setup. */
    public static final String MFA_ENABLED = "MfaEnabled";

    /**
     * {@code {userId, email, name, by}} after two-step sign-in was turned off ({@code by} = SELF) or
     * reset by an administrator ({@code by} = ADMIN): notification-service tells the person.
     */
    public static final String MFA_DISABLED = "MfaDisabled";

    /**
     * {@code {userId, email, name, device, ip, signedInAt, sessionsUrl}}: a person signed in from a browser
     * and network not seen before on their account (module 3.3, suspicious sign-in). Sent as a security
     * notice by notification-service.
     */
    public static final String NEW_DEVICE_SIGN_IN = "NewDeviceSignIn";

    /**
     * {@code {metric, value}}: the current total of a stock metric identity owns (USERS = people who
     * are not deactivated), for platform-service usage (module 5.6). Published in the company's context.
     */
    public static final String USAGE_REPORTED = "UsageReported";

    private IdentityEvents() {}
}
