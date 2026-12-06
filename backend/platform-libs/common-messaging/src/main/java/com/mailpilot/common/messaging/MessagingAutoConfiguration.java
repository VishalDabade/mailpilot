package com.mailpilot.common.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventTransport;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * RabbitMQ transport for the outbox relay (D-04). Off unless {@code mailpilot.messaging.enabled=true};
 * then {@code spring.rabbitmq.publisher-confirm-type=correlated} is required and checked at startup.
 */
@AutoConfiguration(
        after = RabbitAutoConfiguration.class,
        beforeName = "com.mailpilot.common.events.EventsAutoConfiguration")
@ConditionalOnProperty(name = "mailpilot.messaging.enabled", havingValue = "true")
@EnableConfigurationProperties(MessagingProperties.class)
@org.springframework.context.annotation.Import(EventListenerConfiguration.class)
public class MessagingAutoConfiguration {

    @Bean
    TopicExchange mailpilotEventsExchange() {
        return ExchangeBuilder.topicExchange(RabbitEventTransport.EXCHANGE)
                .durable(true)
                .build();
    }

    @Bean
    EventTransport rabbitEventTransport(
            RabbitTemplate rabbit,
            ConnectionFactory connectionFactory,
            ObjectMapper json,
            MessagingProperties properties) {
        if (!connectionFactory.isPublisherConfirms()) {
            throw new IllegalStateException(
                    "Set spring.rabbitmq.publisher-confirm-type=correlated: outbox events must be confirmed by the broker.");
        }
        return new RabbitEventTransport(rabbit, json, properties.confirmTimeout());
    }
}
