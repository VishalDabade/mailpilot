package com.mailpilot.common.events.testapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.events.http.EventSignature;
import com.mailpilot.common.events.outbox.OutboxDispatcher;
import com.mailpilot.common.events.testapp.EventsTestApplication.Payload;
import com.mailpilot.common.events.testapp.EventsTestApplication.RecordingHandler;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.web.id.UuidV7;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** Sending to and receiving from other services over HTTP, end to end on PostgreSQL. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_events_http_test",
            "mailpilot.service-prefix=evhttp",
            "mailpilot.events.create-schema=true",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.events.max-attempts=3",
            "mailpilot.events.initial-backoff=0s",
            "spring.application.name=events-test",
            "mailpilot.events.http.receiver.enabled=true",
            "mailpilot.events.http.receiver.secrets.platform-service=platform-shared-secret-1",
        })
@AutoConfigureMockMvc
class HttpPushIntegrationTest {

    static final StubReceiver STUB = new StubReceiver();
    static final String PLATFORM_SECRET = "platform-shared-secret-1";

    @DynamicPropertySource
    static void stub(DynamicPropertyRegistry registry) {
        // All fields of a list entry must come from one property source (Spring Boot does not merge list items)
        registry.add("mailpilot.events.http.subscriptions[0].name", () -> "stub");
        registry.add("mailpilot.events.http.subscriptions[0].url", STUB::url);
        registry.add("mailpilot.events.http.subscriptions[0].event-types[0]", () -> "push.thing.*");
        registry.add("mailpilot.events.http.subscriptions[0].secret", () -> "stub-shared-secret-123");
    }

    @AfterAll
    static void stop() {
        STUB.close();
    }

    @Autowired
    private EventPublisher events;

    @Autowired
    private OutboxDispatcher dispatcher;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RecordingHandler recording;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void reset() {
        jdbc.update("delete from evhttp_outbox_event");
        jdbc.update("delete from evhttp_processed_event");
        STUB.received.clear();
        STUB.status = 202;
        recording.seen.clear();
    }

    private String statusOf(UUID id) {
        return jdbc.queryForObject("select status from evhttp_outbox_event where id = ?", String.class, id);
    }

    // ---------------------------------------------------------------- sending

    @Test
    void ownEventsArePushedSignedAndMarkedDelivered() throws Exception {
        UUID id = tx.execute(s -> events.publish("push.thing.created.v1", "thing/1", new Payload("x", 3)));

        dispatcher.dispatchOnce();

        assertThat(STUB.received).hasSize(1);
        StubReceiver.Received r = STUB.received.getFirst();
        assertThat(r.headers().get("source")).isEqualTo("events-test");
        assertThat(EventSignature.verify(
                        "stub-shared-secret-123",
                        r.headers().get("timestamp"),
                        r.headers().get("signature"),
                        r.body(),
                        Instant.now(),
                        Duration.ofMinutes(5)))
                .as("receiver can verify the signature")
                .isTrue();
        EventEnvelope sent = json.readValue(r.body(), EventEnvelope.class);
        assertThat(sent.id()).isEqualTo(id);
        assertThat(sent.dataAs(Payload.class).name()).isEqualTo("x");
        assertThat(statusOf(id)).isEqualTo("DELIVERED");
    }

    @Test
    void failedPushIsRetriedAndNotRepeatedAfterSuccess() {
        STUB.status = 503;
        UUID id = tx.execute(s -> events.publish("push.thing.created.v1", "thing/1", new Payload("x", 3)));

        dispatcher.dispatchOnce();
        assertThat(statusOf(id)).isEqualTo("PENDING");
        STUB.status = 202;
        dispatcher.dispatchOnce();
        assertThat(statusOf(id)).isEqualTo("DELIVERED");

        jdbc.update("update evhttp_outbox_event set status = 'PENDING' where id = ?", id);
        dispatcher.dispatchOnce();
        assertThat(STUB.received)
                .as("one failed attempt + one success, no repeat")
                .hasSize(2);
    }

    @Test
    void eventsNotSubscribedToStayLocal() {
        tx.execute(s -> events.publish("test.thing.created.v1", "thing/1", new Payload("x", 3)));

        dispatcher.dispatchOnce();

        assertThat(STUB.received).isEmpty();
        assertThat(recording.seen).hasSize(1);
    }

    // ---------------------------------------------------------------- receiving

    private String envelope(UUID id, String type, String source) {
        return """
                {"id":"%s","type":"%s","source":"%s","subject":"thing/1","time":"2026-11-28T10:00:00Z",
                 "correlationId":"abc12345-corr","actorId":null,"data":{"name":"from-platform","amount":9}}"""
                .formatted(id, type, source);
    }

    private ResultActions send(String body, String source, String secret, long timestamp) throws Exception {
        return mvc.perform(post("/internal/events")
                .contentType(MediaType.APPLICATION_JSON)
                .header(EventSignature.SOURCE_HEADER, source)
                .header(EventSignature.TIMESTAMP_HEADER, Long.toString(timestamp))
                .header(EventSignature.SIGNATURE_HEADER, EventSignature.sign(secret, timestamp, body))
                .content(body));
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }

    @Test
    void signedEventIsAcceptedStoredAndHandledLocally() throws Exception {
        UUID id = UuidV7.generate();

        send(envelope(id, "test.thing.created.v1", "platform-service"), "platform-service", PLATFORM_SECRET, now())
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.eventId").value(id.toString()))
                .andExpect(jsonPath("$.data.duplicate").value(false));

        assertThat(statusOf(id)).isEqualTo("PENDING");
        dispatcher.dispatchOnce();
        assertThat(recording.seen).singleElement().satisfies(seen -> {
            assertThat(seen.eventId()).isEqualTo(id);
            assertThat(seen.payloadName()).isEqualTo("from-platform");
        });
    }

    @Test
    void duplicateDeliveryIsAcknowledgedButStoredOnce() throws Exception {
        UUID id = UuidV7.generate();
        String body = envelope(id, "test.thing.created.v1", "platform-service");

        send(body, "platform-service", PLATFORM_SECRET, now()).andExpect(status().isAccepted());
        send(body, "platform-service", PLATFORM_SECRET, now())
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.duplicate").value(true));

        assertThat(jdbc.queryForObject("select count(*) from evhttp_outbox_event where id = ?", Integer.class, id))
                .isEqualTo(1);
    }

    @Test
    void forgedStaleUnknownOrMismatchedSendersAre401() throws Exception {
        String body = envelope(UuidV7.generate(), "test.thing.created.v1", "platform-service");

        send(body, "platform-service", "wrong-secret-000000", now())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_SIGNATURE"));
        send(body, "platform-service", PLATFORM_SECRET, now() - 3600).andExpect(status().isUnauthorized());
        send(body, "unknown-service", PLATFORM_SECRET, now()).andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
        String claimsOtherSource = envelope(UuidV7.generate(), "test.thing.created.v1", "analytics-service");
        send(claimsOtherSource, "platform-service", PLATFORM_SECRET, now()).andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("select count(*) from evhttp_outbox_event", Integer.class))
                .isZero();
    }

    @Test
    void invalidEnvelopesAre400() throws Exception {
        send("{not json", "platform-service", PLATFORM_SECRET, now())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MALFORMED_REQUEST"));
        send("{\"source\":\"platform-service\",\"type\":\"Bad\"}", "platform-service", PLATFORM_SECRET, now())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.length()").value(5));
    }

    @Test
    void receivedEventsAreNeverForwardedAgain() throws Exception {
        UUID id = UuidV7.generate();
        send(envelope(id, "push.thing.created.v1", "platform-service"), "platform-service", PLATFORM_SECRET, now())
                .andExpect(status().isAccepted());

        dispatcher.dispatchOnce();

        assertThat(STUB.received)
                .as("matches the subscription, but it is not our own event")
                .isEmpty();
        assertThat(statusOf(id)).isEqualTo("DELIVERED");
    }
}
