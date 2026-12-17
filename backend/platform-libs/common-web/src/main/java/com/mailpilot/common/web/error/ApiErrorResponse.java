package com.mailpilot.common.web.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mailpilot.common.web.trace.TraceIds;

/** Standard error envelope (ADR 0004): {@code { "error": {code, message, details}, "traceId": "..." }}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(ApiError error, String traceId) {

    public static ApiErrorResponse of(ApiError error) {
        return new ApiErrorResponse(error, TraceIds.current());
    }
}
