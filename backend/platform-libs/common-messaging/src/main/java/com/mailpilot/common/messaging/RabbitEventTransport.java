package com.mailpilot.common.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventTransport;
import com.mailpilot.common.web.TraceIds;
import java.time.Duration;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageBuilderSupport;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/**
 * Publishes outbox events to the {@code mp.events} topic exchange with the event type as routing key.
 * Messages are persistent and each send waits for the broker's publisher confirm, so an event leaves
 * the outbox only once RabbitMQ has stored it.
 */
public class RabbitEventTransport implements EventTransport {

    public static final String EXCHANGE = "mp.events";
    public static final String HEADER_TYPE = "mp-event-type";
    public static final String HEADER_VERSION = "mp-event-version";
    public static final String HEADER_TENANT = "mp-tenant-id";

    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    private final Duration confirmTimeout;

    public RabbitEventTransport(RabbitTemplate rabbit, ObjectMapper json, Duration confirmTimeout) {
        this.rabbit = rabbit;
        this.json = json;
        this.confirmTimeout = confirmTimeout;
    }

    @Override
    public void send(EventEnvelope envelope) throws Exception {
        CorrelationData correlation = new CorrelationData(envelope.eventId().toString());
        rabbit.send(EXCHANGE, envelope.type(), toMessage(envelope), correlation);
        CorrelationData.Confirm confirm;
        try {
            confirm = correlation.getFuture().get(confirmTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new TimeoutException("No publisher confirm from RabbitMQ within " + confirmTimeout);
        }
        if (!confirm.isAck()) {
            throw new IllegalStateException("RabbitMQ refused the event: " + confirm.getReason());
        }
    }

    Message toMessage(EventEnvelope envelope) throws Exception {
        MessageBuilderSupport<Message> builder = MessageBuilder.withBody(json.writeValueAsBytes(envelope))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding("UTF-8")
                .setMessageId(envelope.eventId().toString())
                .setType(envelope.type())
                .setTimestamp(Date.from(envelope.occurredAt()))
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setHeader(HEADER_TYPE, envelope.type())
                .setHeader(HEADER_VERSION, envelope.version());
        if (envelope.tenantId() != null) {
            builder.setHeader(HEADER_TENANT, envelope.tenantId().toString());
        }
        if (envelope.traceId() != null) {
            builder.setHeader(TraceIds.HEADER, envelope.traceId());
        }
        return builder.build();
    }

    /** Reads an envelope in a {@code @RabbitListener}; pass it to {@code IdempotentConsumer.handleOnce}. */
    public static EventEnvelope read(Message message, ObjectMapper json) throws java.io.IOException {
        return json.readValue(message.getBody(), EventEnvelope.class);
    }
}
