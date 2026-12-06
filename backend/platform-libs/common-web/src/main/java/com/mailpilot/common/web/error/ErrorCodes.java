package com.mailpilot.common.web.error;

/** Stable error codes shared by all services (plan appendix 21.3). */
public final class ErrorCodes {

    public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    public static final String BAD_REQUEST = "BAD_REQUEST";
    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String PERMISSION_DENIED = "PERMISSION_DENIED";
    public static final String TENANT_MISMATCH = "TENANT_MISMATCH";
    public static final String IDENTITY_MISMATCH = "IDENTITY_MISMATCH";
    public static final String WORKSPACE_ACCESS_DENIED = "WORKSPACE_ACCESS_DENIED";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";
    public static final String CONFLICT = "CONFLICT";
    public static final String DUPLICATE = "DUPLICATE";
    public static final String STALE_VERSION = "STALE_VERSION";
    public static final String INVALID_STATE_TRANSITION = "INVALID_STATE_TRANSITION";
    public static final String QUOTA_EXCEEDED = "QUOTA_EXCEEDED";
    public static final String RATE_LIMITED = "RATE_LIMITED";
    public static final String PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private ErrorCodes() {}
}
