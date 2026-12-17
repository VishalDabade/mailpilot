package com.mailpilot.platform.audit.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.platform.audit}
 *
 * @param retention how long entries are kept; the database refuses removing entries younger than a year
 * @param exportLimit most rows one CSV export holds; narrow the filters for more
 */
@ConfigurationProperties("mailpilot.platform.audit")
public record AuditProperties(@DefaultValue("730d") Duration retention, @DefaultValue("50000") int exportLimit) {

    public AuditProperties {
        if (retention.toDays() < 365) {
            throw new IllegalArgumentException("mailpilot.platform.audit.retention must be at least 365 days");
        }
    }
}
