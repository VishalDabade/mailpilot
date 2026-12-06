package com.mailpilot.common.web.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Base class of all expected API errors. The {@code code} is a stable value from the error-code
 * catalogue (plan 21.3); the message is safe to show to users.
 */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;
    private final String code;
    private final transient List<ApiErrorResponse.FieldErrorDetail> details;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, List.of());
    }

    public ApiException(
            HttpStatus status, String code, String message, List<ApiErrorResponse.FieldErrorDetail> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<ApiErrorResponse.FieldErrorDetail> details() {
        return details;
    }
}
