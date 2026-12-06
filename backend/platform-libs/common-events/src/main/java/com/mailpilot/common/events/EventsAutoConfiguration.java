package com.mailpilot.common.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Outbox publisher and idempotent consumer for every service with a DataSource. The relay runs only
 * when an {@link EventTransport} exists (common-messaging provides the RabbitMQ one); until then
 * events stay safely in the outbox.
 */
@AutoConfiguration(
        after = {DataSourceAutoConfiguration.class, TransactionAutoConfiguration.class, JacksonAutoConfiguration.class},
        afterName = "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration")
@ConditionalOnBean(DataSource.class)
@EnableConfigurationProperties(EventsProperties.class)
public class EventsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock mailpilotEventsClock() {
        return Clock.systemUTC();
    }

    @Bean
    OutboxEventPublisher outboxEventPublisher(DataSource dataSource, ObjectMapper json, ObjectProvider<Clock> clock) {
        return new OutboxEventPublisher(JdbcClient.create(dataSource), json, clock.getObject());
    }

    @Bean
    IdempotentConsumer idempotentConsumer(
            DataSource dataSource, PlatformTransactionManager txManager, ObjectProvider<Clock> clock) {
        return new IdempotentConsumer(
                JdbcClient.create(dataSource), new TransactionTemplate(txManager), clock.getObject());
    }

    @Bean
    EventDispatcher eventDispatcher(ObjectProvider<DomainEventHandler> handlers, IdempotentConsumer consumer) {
        return new EventDispatcher(handlers.orderedStream().toList(), consumer);
    }

    @Bean
    OutboxSchemaCheck outboxSchemaCheck(DataSource dataSource, ObjectProvider<EventTransport> transport) {
        return new OutboxSchemaCheck(JdbcClient.create(dataSource), transport.getIfAvailable() != null);
    }

    @Bean
    @ConditionalOnBean(EventTransport.class)
    OutboxRelay outboxRelay(
            DataSource dataSource,
            PlatformTransactionManager txManager,
            EventTransport transport,
            ObjectMapper json,
            ObjectProvider<Clock> clock,
            EventsProperties properties) {
        return new OutboxRelay(
                JdbcClient.create(dataSource),
                new TransactionTemplate(txManager),
                transport,
                json,
                clock.getObject(),
                properties.relay());
    }

    @Bean
    @ConditionalOnBean(OutboxRelay.class)
    @ConditionalOnProperty(name = "mailpilot.events.relay.enabled", matchIfMissing = true)
    OutboxRelayRunner outboxRelayRunner(OutboxRelay relay, EventsProperties properties) {
        return new OutboxRelayRunner(relay, properties.relay());
    }
}
