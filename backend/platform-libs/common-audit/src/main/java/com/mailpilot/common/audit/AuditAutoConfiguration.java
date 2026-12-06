package com.mailpilot.common.audit;

import com.mailpilot.common.events.OutboxEventPublisher;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;

/** {@link AuditRecorder} for every service that publishes events. */
@AutoConfiguration(afterName = "com.mailpilot.common.events.EventsAutoConfiguration")
@ConditionalOnBean(OutboxEventPublisher.class)
public class AuditAutoConfiguration {

    @Bean
    AuditRecorder auditRecorder(OutboxEventPublisher events) {
        return new AuditRecorder(events);
    }
}
