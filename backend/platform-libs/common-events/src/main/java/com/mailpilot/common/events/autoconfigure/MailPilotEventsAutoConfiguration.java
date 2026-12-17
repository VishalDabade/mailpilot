package com.mailpilot.common.events.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventActorResolver;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.events.outbox.OutboxDispatcher;
import com.mailpilot.common.events.outbox.OutboxEventPublisher;
import com.mailpilot.common.events.outbox.OutboxProperties;
import com.mailpilot.common.events.outbox.OutboxSchemaCheck;
import com.mailpilot.common.events.outbox.OutboxSchemaInitializer;
import com.mailpilot.common.events.outbox.OutboxTables;
import com.mailpilot.common.events.outbox.OutboxWorker;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Outbox publishing and in-service delivery (coding standards 14.3; no message broker). */
@AutoConfiguration(
        after = {
            HibernateJpaAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class
        })
@EnableConfigurationProperties(OutboxProperties.class)
public class MailPilotEventsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EventActorResolver noEventActorResolver() {
        return Optional::empty;
    }

    @Bean
    @ConditionalOnMissingBean
    public Clock mailpilotEventsClock() {
        return Clock.systemUTC();
    }

    /** Table names from {@code mailpilot.service-prefix}: all services share one schema. */
    @Bean
    @ConditionalOnMissingBean
    public OutboxTables outboxTables(Environment env) {
        return OutboxTables.forPrefix(env.getProperty("mailpilot.service-prefix"));
    }

    @Bean
    @ConditionalOnMissingBean
    public EventPublisher eventPublisher(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            EventActorResolver actors,
            Clock clock,
            OutboxProperties props,
            Environment env,
            OutboxTables tables) {
        String source =
                props.source() != null ? props.source() : env.getProperty("spring.application.name", "unknown-service");
        return new OutboxEventPublisher(jdbc, mapper, actors, clock, source, tables);
    }

    /** Asks platform-service's notification centre to tell people something (F-06). */
    @Bean
    @ConditionalOnMissingBean
    public Notifier notifier(EventPublisher events) {
        return new Notifier(events);
    }

    @Bean
    @ConditionalOnProperty(name = "mailpilot.events.create-schema", havingValue = "true")
    public OutboxSchemaInitializer outboxSchemaInitializer(JdbcTemplate jdbc, OutboxTables tables) {
        return new OutboxSchemaInitializer(jdbc, tables);
    }

    @Bean
    public OutboxSchemaCheck outboxSchemaCheck(JdbcTemplate jdbc, OutboxTables tables) {
        return new OutboxSchemaCheck(jdbc, tables);
    }

    @Bean
    public OutboxDispatcher outboxDispatcher(
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            ObjectProvider<EventHandler> handlers,
            ObjectMapper mapper,
            OutboxProperties props,
            Clock clock,
            OutboxTables tables) {
        return new OutboxDispatcher(jdbc, txManager, handlers.orderedStream().toList(), mapper, props, clock, tables);
    }

    @Bean
    @ConditionalOnProperty(name = "mailpilot.events.dispatcher-enabled", havingValue = "true", matchIfMissing = true)
    public OutboxWorker outboxWorker(OutboxDispatcher dispatcher, OutboxProperties props, Clock clock) {
        return new OutboxWorker(dispatcher, props, clock);
    }
}
