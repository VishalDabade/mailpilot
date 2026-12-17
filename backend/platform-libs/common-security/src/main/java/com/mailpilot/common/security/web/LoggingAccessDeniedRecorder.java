package com.mailpilot.common.security.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Default {@link AccessDeniedRecorder}: one WARN line per refused request on the security log. */
public class LoggingAccessDeniedRecorder implements AccessDeniedRecorder {

    private static final Logger log = LoggerFactory.getLogger("mailpilot.security.access");

    @Override
    public void record(AccessDenial denial) {
        log.warn(
                "Access refused: outcome={} userId={} method={} path={} permission={}",
                denial.outcome(),
                denial.userId(),
                denial.method(),
                denial.path(),
                denial.permission());
    }
}
