package com.mailpilot.common.events.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class OutboxPropertiesTest {

    private final OutboxProperties props = new OutboxProperties(
            "svc",
            true,
            Duration.ofSeconds(1),
            50,
            Duration.ofMinutes(5),
            10,
            Duration.ofSeconds(5),
            Duration.ofHours(1),
            Duration.ofDays(30));

    @Test
    void backoffDoublesUpToTheMaximum() {
        assertThat(props.backoffAfter(1)).isEqualTo(Duration.ofSeconds(5));
        assertThat(props.backoffAfter(2)).isEqualTo(Duration.ofSeconds(10));
        assertThat(props.backoffAfter(5)).isEqualTo(Duration.ofSeconds(80));
        assertThat(props.backoffAfter(20)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void eventTypeFormat() {
        assertThat(OutboxEventPublisher.TYPE
                        .matcher("audience.contact.created.v1")
                        .matches())
                .isTrue();
        assertThat(OutboxEventPublisher.TYPE.matcher("audit.entity.changed.v12").matches())
                .isTrue();
        assertThat(OutboxEventPublisher.TYPE.matcher("audience.contact.created").matches())
                .isFalse();
        assertThat(OutboxEventPublisher.TYPE
                        .matcher("Audience.Contact.Created.v1")
                        .matches())
                .isFalse();
    }
}
