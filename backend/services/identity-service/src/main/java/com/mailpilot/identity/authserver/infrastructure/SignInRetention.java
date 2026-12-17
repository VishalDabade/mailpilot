package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.AccessLogService;
import com.mailpilot.identity.account.application.SignInHistory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Removes old sign-in and access log records; running it in several instances at once does no harm. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        name = "mailpilot.identity.sign-in-retention.enabled",
        havingValue = "true",
        matchIfMissing = true)
public class SignInRetention {

    private final SignInHistory history;
    private final AccessLogService accessLog;

    public SignInRetention(SignInHistory history, AccessLogService accessLog) {
        this.history = history;
        this.accessLog = accessLog;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT12H")
    public void run() {
        history.removeOld();
        accessLog.removeOld();
    }
}
