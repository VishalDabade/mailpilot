package com.mailpilot.common.web.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * Error envelope: {@code {error{code,message,details}, timestamp, path, traceId}} (plan 10.1).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(ErrorBody error, Instant timestamp, String path, String traceId) {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ErrorBody(String code, String message, List<FieldErrorDetail> details) {}

    public record FieldErrorDetail(String field, String message) {}

    public static ApiErrorResponse of(
            String code, String message, List<FieldErrorDetail> details, String path, String traceId) {
        return new ApiErrorResponse(
                new ErrorBody(code, message, details == null ? List.of() : List.copyOf(details)),
                Instant.now(),
                path,
                traceId);
    }
}
