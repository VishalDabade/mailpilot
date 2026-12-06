package com.mailpilot.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mailpilot.common.events.EventEnvelope;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class RabbitEventTransportTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final AtomicReference<Message> sent = new AtomicReference<>();

    private final EventEnvelope event = new EventEnvelope(
            UUID.randomUUID(),
            "GreetingCreated",
            1,
            Instant.parse("2026-01-02T03:04:05.123456Z"),
            "Greeting",
            UUID.randomUUID(),
            UUID.randomUUID(),
            null,
            UUID.randomUUID(),
            "trace-1234",
            json.createObjectNode().put("greetingId", "x"));

    private void brokerAnswers(Boolean ack) {
        doAnswer(inv -> {
                    sent.set(inv.getArgument(2));
                    CorrelationData correlation = inv.getArgument(3);
                    if (ack != null) {
                        correlation.getFuture().complete(new CorrelationData.Confirm(ack, ack ? null : "queue full"));
                    }
                    return null;
                })
                .when(rabbit)
                .send(eq("mp.events"), eq("GreetingCreated"), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void publishesPersistentMessageWithEnvelopeAndHeaders() throws Exception {
        brokerAnswers(true);
        new RabbitEventTransport(rabbit, json, Duration.ofSeconds(1)).send(event);

        Message message = sent.get();
        assertThat(message.getMessageProperties().getMessageId())
                .isEqualTo(event.eventId().toString());
        assertThat(message.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(message.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat((String) message.getMessageProperties().getHeader("mp-tenant-id"))
                .isEqualTo(event.tenantId().toString());
        assertThat((String) message.getMessageProperties().getHeader("X-Correlation-Id"))
                .isEqualTo("trace-1234");
        assertThat((Integer) message.getMessageProperties().getHeader("mp-event-version"))
                .isEqualTo(1);
        assertThat(RabbitEventTransport.read(message, json)).isEqualTo(event);
    }

    @Test
    void brokerNackFailsTheSendSoTheEventStaysInTheOutbox() {
        brokerAnswers(false);
        assertThatThrownBy(() -> new RabbitEventTransport(rabbit, json, Duration.ofSeconds(1)).send(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("queue full");
    }

    @Test
    void missingConfirmTimesOut() {
        brokerAnswers(null);
        assertThatThrownBy(() -> new RabbitEventTransport(rabbit, json, Duration.ofMillis(50)).send(event))
                .isInstanceOf(TimeoutException.class);
    }

    @Test
    void offByDefault() {
        assertThat(new MessagingProperties(null, null).enabled()).isFalse();
    }
}
