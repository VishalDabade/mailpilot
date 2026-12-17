package com.mailpilot.common.security.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.security.web.AccessDeniedRecorder.AccessDenial;
import com.mailpilot.common.security.web.AccessDeniedRecorder.Outcome;
import com.mailpilot.common.web.error.ApiError;
import com.mailpilot.common.web.error.ApiErrorResponse;
import com.mailpilot.common.web.error.ErrorCodes;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/** 401 and 403 from the security filter chain in the standard error envelope (ADR 0004). */
public class SecurityErrorWriter {

    private final ObjectMapper mapper;
    private final AccessDeniedRecorder recorder;

    public SecurityErrorWriter(ObjectMapper mapper, AccessDeniedRecorder recorder) {
        this.mapper = mapper;
        this.recorder = recorder;
    }

    public AuthenticationEntryPoint entryPoint() {
        return (request, response, ex) -> {
            recordSafely(AccessDenial.of(request, null, null, Outcome.UNAUTHENTICATED));
            response.setHeader("WWW-Authenticate", "Bearer");
            if (isInvalidToken(ex)) {
                write(
                        response,
                        HttpStatus.UNAUTHORIZED,
                        ErrorCodes.INVALID_TOKEN,
                        "The access token is invalid or expired");
            } else {
                write(response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED, "Authentication required");
            }
        };
    }

    public AccessDeniedHandler accessDeniedHandler() {
        return (request, response, ex) -> write(
                response,
                HttpStatus.FORBIDDEN,
                ErrorCodes.PERMISSION_DENIED,
                "You do not have access to this resource");
    }

    private void recordSafely(AccessDenial denial) {
        try {
            recorder.record(denial);
        } catch (RuntimeException e) {
            // Recording is best effort: the 401 must still be returned.
        }
    }

    public void write(HttpServletResponse response, HttpStatus status, String code, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), ApiErrorResponse.of(ApiError.of(code, message)));
    }

    private static boolean isInvalidToken(AuthenticationException ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof InvalidBearerTokenException
                    || t instanceof org.springframework.security.oauth2.core.OAuth2AuthenticationException) {
                return true;
            }
        }
        return false;
    }
}
