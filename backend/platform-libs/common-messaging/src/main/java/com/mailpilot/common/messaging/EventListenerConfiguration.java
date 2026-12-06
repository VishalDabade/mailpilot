package com.mailpilot.common.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import java.util.ArrayList;
import java.util.List;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerEndpoint;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Consumes the domain events this service handles (D-04). One durable queue per service,
 * {@code <application>.events}, bound to {@code mp.events} for every type an
 * {@link com.mailpilot.common.events.DomainEventHandler} wants. Failures are retried by the listener
 * (spring.rabbitmq.listener.simple.retry.*), then dead-lettered to {@code <application>.events.dlq}.
 */
@Configuration(proxyBeanMethods = false)
class EventListenerConfiguration {

    static final String DLX = "mp.events.dlx";

    @Bean
    Declarables mailpilotEventQueues(
            @Value("${spring.application.name}") String application, TopicExchange events, EventDispatcher dispatcher) {
        String queue = application + ".events";
        DirectExchange dlx = new DirectExchange(DLX, true, false);
        Queue main = QueueBuilder.durable(queue)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(queue + ".dlq")
                .build();
        Queue dead = QueueBuilder.durable(queue + ".dlq").build();
        List<Declarable> all = new ArrayList<>(
                List.of(dlx, main, dead, BindingBuilder.bind(dead).to(dlx).with(queue + ".dlq")));
        for (String type : dispatcher.eventTypes()) {
            Binding binding = BindingBuilder.bind(main).to(events).with(type);
            all.add(binding);
        }
        return new Declarables(all);
    }

    @Bean
    SimpleMessageListenerContainer mailpilotEventListener(
            @Value("${spring.application.name}") String application,
            SimpleRabbitListenerContainerFactory factory,
            EventDispatcher dispatcher,
            ObjectMapper json) {
        SimpleRabbitListenerEndpoint endpoint = new SimpleRabbitListenerEndpoint();
        endpoint.setId("mailpilot-events");
        endpoint.setQueueNames(application + ".events");
        endpoint.setMessageListener(message -> {
            try {
                dispatcher.dispatch(RabbitEventTransport.read(message, json));
            } catch (java.io.IOException unreadable) {
                throw new AmqpRejectAndDontRequeueException("Unreadable event envelope", unreadable);
            }
        });
        return factory.createListenerContainer(endpoint);
    }
}
