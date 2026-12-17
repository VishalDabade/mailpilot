package com.mailpilot.gateway.filter;

/** Header names shared with the services (common-web, common-security, common-audit). */
public final class GatewayHeaders {

    public static final String CORRELATION_ID = "X-Correlation-Id";
    public static final String USER_ID = "X-User-Id";

    /** Exchange attribute holding the correlation id, for logging and error bodies. */
    public static final String CORRELATION_ATTR = "mailpilot.correlationId";

    private GatewayHeaders() {}
}
