package com.mailpilot.common.security.web;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.UUID;

/**
 * Records every refused request (plan F-03: the access log). The default only logs; identity-service replaces it
 * with one that stores {@code access_event} rows. Implementations must never throw: a failure to record must not
 * change the response.
 */
public interface AccessDeniedRecorder {

    enum Outcome {
        /** 401: no token, or an invalid or expired one. */
        UNAUTHENTICATED,
        /** 403: signed in, but without the required permission. */
        DENIED
    }

    /**
     * One refused request. No personal data: ids, method, path template and the permission only.
     *
     * @param userId the caller, {@code null} for 401
     * @param permission the permission that was required, {@code null} when not known (401)
     */
    record AccessDenial(
            Instant occurredAt,
            UUID userId,
            String method,
            String path,
            String permission,
            Outcome outcome,
            String clientIp) {

        public static AccessDenial of(HttpServletRequest request, UUID userId, String permission, Outcome outcome) {
            return new AccessDenial(
                    Instant.now(),
                    userId,
                    request.getMethod(),
                    request.getRequestURI(),
                    permission,
                    outcome,
                    request.getRemoteAddr());
        }
    }

    void record(AccessDenial denial);
}
