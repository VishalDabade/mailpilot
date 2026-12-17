package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.common.security.web.AccessDeniedRecorder;
import com.mailpilot.identity.account.application.AccessLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stores identity-service's refused API requests in the access log ({@code access_event}). Other
 * services log theirs until they report them to identity-service (planned with their first build step).
 */
@Component
public class DatabaseAccessDeniedRecorder implements AccessDeniedRecorder {

    private static final Logger log = LoggerFactory.getLogger("mailpilot.security.access");

    private final AccessLogService accessLog;

    public DatabaseAccessDeniedRecorder(AccessLogService accessLog) {
        this.accessLog = accessLog;
    }

    @Override
    public void record(AccessDenial d) {
        log.warn(
                "Access refused: outcome={} userId={} method={} path={} permission={}",
                d.outcome(),
                d.userId(),
                d.method(),
                d.path(),
                d.permission());
        try {
            accessLog.record(new AccessLogService.Denial(
                    d.occurredAt(),
                    d.userId(),
                    d.method(),
                    d.path(),
                    d.permission(),
                    d.outcome().name(),
                    d.clientIp()));
        } catch (RuntimeException e) {
            log.error("Could not write the access log", e); // the refusal itself must still be returned
        }
    }
}
