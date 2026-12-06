package com.mailpilot.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.web.TraceIds;
import com.mailpilot.common.web.error.ApiErrorResponse;
import com.mailpilot.common.web.error.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;

/** Writes security failures (filter chain level) in the standard error envelope. */
public class SecurityErrorWriter {

    private final ObjectMapper objectMapper;

    public SecurityErrorWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void unauthorized(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        write(request, response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED, "Sign in again.");
    }

    public void forbidden(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        write(
                request,
                response,
                HttpStatus.FORBIDDEN,
                ErrorCodes.PERMISSION_DENIED,
                "You do not have permission to do this.");
    }

    public void write(
            HttpServletRequest request, HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getOutputStream(),
                ApiErrorResponse.of(code, message, null, request.getRequestURI(), TraceIds.current()));
    }
}
