package com.mailpilot.common.web;

import org.slf4j.MDC;

/** Access to the correlation id of the current request. */
public final class TraceIds {

    /** MDC key and log field name. */
    public static final String MDC_KEY = "traceId";

    /** HTTP header carrying the correlation id between gateway, services and clients. */
    public static final String HEADER = "X-Correlation-Id";

    private TraceIds() {}

    public static String current() {
        return MDC.get(MDC_KEY);
    }
}
