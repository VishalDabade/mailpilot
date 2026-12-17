package com.mailpilot.common.web.trace;

import org.slf4j.MDC;

/**
 * Current trace identifier for responses and logs: the distributed-tracing trace id when tracing is
 * on (Micrometer puts {@code traceId} in the MDC), otherwise the request's correlation id.
 */
public final class TraceIds {

    public static final String MDC_TRACE_ID = "traceId";

    private TraceIds() {}

    public static String current() {
        String traceId = MDC.get(MDC_TRACE_ID);
        if (traceId != null && !traceId.isBlank()) {
            return traceId;
        }
        return MDC.get(CorrelationIdFilter.MDC_KEY);
    }
}
