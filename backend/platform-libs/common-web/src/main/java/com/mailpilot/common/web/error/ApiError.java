package com.mailpilot.common.web.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

public record ApiError(
        String code, String message, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ApiFieldError> details) {

    public ApiError {
        details = details == null ? List.of() : List.copyOf(details);
    }

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, List.of());
    }
}
