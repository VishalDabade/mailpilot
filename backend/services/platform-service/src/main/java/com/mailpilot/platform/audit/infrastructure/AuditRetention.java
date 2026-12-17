package com.mailpilot.platform.audit.infrastructure;

import com.mailpilot.platform.audit.application.AuditLogService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Removes audit entries past the retention period, each night; several instances at once do no harm. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "mailpilot.platform.audit.retention-enabled", havingValue = "true", matchIfMissing = true)
public class AuditRetention {

    private final AuditLogService log;

    public AuditRetention(AuditLogService log) {
        this.log = log;
    }

    @Scheduled(cron = "${mailpilot.platform.audit.retention-cron:0 30 2 * * *}")
    public void run() {
        log.removeOld();
    }
}
