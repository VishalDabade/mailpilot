package com.mailpilot.common.web.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Base class for expected business/API errors. Thrown anywhere in a service, rendered by
 * {@link GlobalExceptionHandler} as the standard error envelope. Use the subclasses.
 */
public abstract class MailPilotException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final transient List<ApiFieldError> details;

    protected MailPilotException(HttpStatus status, String code, String message, List<ApiFieldError> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public List<ApiFieldError> getDetails() {
        return details;
    }

    public ApiError toApiError() {
        return new ApiError(code, getMessage(), details);
    }
}
