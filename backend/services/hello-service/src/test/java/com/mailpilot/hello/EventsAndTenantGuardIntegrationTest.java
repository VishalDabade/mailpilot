package com.mailpilot.hello;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.IdempotentConsumer;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.events.OutboxRelay;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.tenant.guard.SqlTenantGuard;
import com.mailpilot.common.tenant.guard.TenantGuardViolationException;
import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.RecordingEventTransport;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.hello.greeting.domain.Greeting;
import com.mailpilot.hello.greeting.domain.GreetingRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** Phase 0: transactional outbox → relay → consumer dedupe, and the SQL tenant guard, on real MySQL. */
@MailPilotIntegrationTest
@Import(EventsAndTenantGuardIntegrationTest.Broker.class)
class EventsAndTenantGuardIntegrationTest {

    @TestConfiguration
    static class Broker {
        @Bean
        RecordingEventTransport recordingEventTransport() {
            return new RecordingEventTransport();
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    RecordingEventTransport broker;

    @Autowired
    OutboxRelay relay;

    @Autowired
    OutboxEventPublisher publisher;

    @Autowired
    IdempotentConsumer consumer;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    GreetingRepository greetings;

    @Autowired
    EntityManager em;

    @Autowired
    TenantTableRegistry tenantTables;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    void resetBroker() {
        broker.clear();
    }

    private UUID createGreetingViaApi(TestJwt.Builder token, String traceId) throws Exception {
        String body = mvc.perform(post("/api/v1/hello/greetings")
                        .header(
                                "Authorization",
                                token.perms("hello.greeting.create").bearer())
                        .header("X-Correlation-Id", traceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"event test\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(json.readTree(body).at("/data/id").asText());
    }

    private Map<String, Object> outboxRow(UUID aggregateId) {
        return outboxRow(aggregateId, "GreetingCreated");
    }

    private Map<String, Object> outboxRow(UUID aggregateId, String type) {
        return jdbc.sql("SELECT * FROM outbox_event WHERE aggregate_id = ? AND event_type = ?")
                .params(UuidBytes.toBytes(aggregateId), type)
                .query()
                .singleRow();
    }

    // ---- outbox and relay ------------------------------------------------------------------------

    @Test
    void creatingAGreetingWritesAnOutboxEventWithTheTokenIdentity() throws Exception {
        UUID tenant = UUID.randomUUID();
        TestJwt.Builder token = TestJwt.tenantUser(tenant);
        UUID user = token.userId();
        UUID greetingId = createGreetingViaApi(token, "trace-outbox-0001");

        Map<String, Object> row = outboxRow(greetingId);
        assertThat(row.get("event_type")).isEqualTo("GreetingCreated");
        assertThat(row.get("event_version")).isEqualTo(1);
        assertThat(UuidBytes.fromBytes((byte[]) row.get("tenant_id"))).isEqualTo(tenant);
        assertThat(UuidBytes.fromBytes((byte[]) row.get("actor_id"))).isEqualTo(user);
        assertThat(row.get("trace_id")).isEqualTo("trace-outbox-0001");
        assertThat(row.get("published_at")).isNull();
        assertThat(json.readTree((String) row.get("payload")).get("greetingId").asText())
                .isEqualTo(greetingId.toString());

        Map<String, Object> audit = outboxRow(greetingId, "AuditableActionPerformed");
        var auditPayload = json.readTree((String) audit.get("payload"));
        assertThat(auditPayload.get("action").asText()).isEqualTo("hello.greeting.created");
        assertThat(auditPayload.get("actorType").asText()).isEqualTo("TENANT");
        assertThat(auditPayload.at("/changes/message").asText()).isEqualTo("event test");
        assertThat(UuidBytes.fromBytes((byte[]) audit.get("tenant_id"))).isEqualTo(tenant);
        assertThat(audit.get("trace_id")).isEqualTo("trace-outbox-0001");
    }

    @Test
    void relaySendsEachEventOnceAndMarksItPublished() throws Exception {
        UUID greetingId = createGreetingViaApi(TestJwt.tenantUser(UUID.randomUUID()), "trace-relay-00001");

        drain();
        List<EventEnvelope> mine = sentFor(greetingId, "GreetingCreated");
        assertThat(mine).hasSize(1);
        assertThat(sentFor(greetingId)).hasSize(2);
        assertThat(mine.get(0).traceId()).isEqualTo("trace-relay-00001");
        assertThat(outboxRow(greetingId).get("published_at")).isNotNull();

        drain();
        assertThat(sentFor(greetingId)).hasSize(2);
    }

    @Test
    void brokerOutageKeepsTheEventAndSchedulesARetry() throws Exception {
        broker.brokerDown(true);
        UUID greetingId = createGreetingViaApi(TestJwt.tenantUser(UUID.randomUUID()), "trace-retry-00001");
        drain();

        Map<String, Object> row = outboxRow(greetingId);
        assertThat(row.get("published_at")).isNull();
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).contains("broker unavailable");
        assertThat(((java.time.LocalDateTime) row.get("next_attempt_at")).toInstant(java.time.ZoneOffset.UTC))
                .isAfter(Instant.now());

        broker.brokerDown(false);
        drain();
        assertThat(sentFor(greetingId)).as("not due yet").isEmpty();

        jdbc.sql("UPDATE outbox_event SET next_attempt_at = ? WHERE aggregate_id = ?")
                .params(java.sql.Timestamp.from(Instant.now().minusSeconds(1)), UuidBytes.toBytes(greetingId))
                .update();
        drain();
        assertThat(sentFor(greetingId, "GreetingCreated")).hasSize(1);
        assertThat(outboxRow(greetingId).get("attempts")).isEqualTo(2);
    }

    @Test
    void rolledBackChangeLeavesNoEvent() {
        UUID aggregate = UUID.randomUUID();
        try (TenantContext.Scope ignored = TenantContext.bind(UUID.randomUUID(), null, null)) {
            tx.executeWithoutResult(status -> {
                publisher.publish("GreetingCreated", 1, "Greeting", aggregate, Map.of());
                status.setRollbackOnly();
            });
        }
        assertThat(jdbc.sql("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?")
                        .param(UuidBytes.toBytes(aggregate))
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void publishingOutsideATransactionIsRefused() {
        assertThatThrownBy(() -> publisher.publish("GreetingCreated", 1, "Greeting", UUID.randomUUID(), Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() ->
                        tx.executeWithoutResult(s -> publisher.publish("greeting.created", 1, "Greeting", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- consumer dedupe -------------------------------------------------------------------------

    private EventEnvelope event(UUID tenant) {
        return new EventEnvelope(
                UuidV7.next(),
                "GreetingCreated",
                1,
                Instant.now(),
                "Greeting",
                null,
                tenant,
                null,
                null,
                "trace-consumer-01",
                json.createObjectNode());
    }

    @Test
    void consumerHandlesAnEventOnceWithTheEventTenantBound() {
        UUID tenantA = UUID.randomUUID();
        UUID greetingOfA;
        try (TenantContext.Scope ignored = TenantContext.bind(tenantA, null, null)) {
            greetingOfA = tx.execute(s -> greetings.save(new Greeting("of A")).getId());
        }
        List<Boolean> seen = new ArrayList<>();
        EventEnvelope forA = event(tenantA);

        assertThat(consumer.handleOnce("hello.test-consumer", forA, e -> {
                    assertThat(TenantContext.requireTenantId()).isEqualTo(tenantA);
                    seen.add(greetings.findById(greetingOfA).isPresent());
                }))
                .isTrue();
        assertThat(consumer.handleOnce("hello.test-consumer", forA, e -> seen.add(null)))
                .as("duplicate")
                .isFalse();
        assertThat(consumer.handleOnce("hello.other-consumer", forA, e -> {}))
                .as("other consumer")
                .isTrue();

        consumer.handleOnce(
                "hello.test-consumer",
                event(UUID.randomUUID()),
                e -> seen.add(greetings.findById(greetingOfA).isPresent()));
        assertThat(seen).containsExactly(true, false);
        assertThat(TenantContext.tenantId()).isEmpty();
    }

    @Test
    void failedHandlerIsRetriedOnRedelivery() {
        EventEnvelope e = event(UUID.randomUUID());
        assertThatThrownBy(() -> consumer.handleOnce("hello.test-consumer", e, x -> {
                    throw new IllegalStateException("boom");
                }))
                .hasMessage("boom");
        assertThat(consumer.handleOnce("hello.test-consumer", e, x -> {})).isTrue();
    }

    // ---- SQL tenant guard ------------------------------------------------------------------------

    private static void assertGuardRejects(Runnable action) {
        assertThatThrownBy(action::run).satisfies(t -> {
            Throwable c = t;
            while (c != null && !(c instanceof TenantGuardViolationException)) {
                c = c.getCause();
            }
            assertThat(c)
                    .as("TenantGuardViolationException in cause chain of " + t)
                    .isNotNull();
        });
    }

    @Test
    void guardKnowsTheTenantTablesFromTheEntities() {
        assertThat(tenantTables.tables()).contains("greeting").doesNotContain("outbox_event", "processed_event");
    }

    @Test
    void handWrittenSqlWithoutTenantPredicateIsRejected() {
        assertGuardRejects(() ->
                jdbc.sql("SELECT COUNT(*) FROM greeting").query(Long.class).single());
        assertGuardRejects(() -> jdbc.sql("UPDATE greeting SET message = ? WHERE id = ?")
                .params("x", UuidBytes.toBytes(UUID.randomUUID()))
                .update());
        assertGuardRejects(() -> tx.execute(
                s -> em.createNativeQuery("select count(*) from greeting").getSingleResult()));
    }

    @Test
    void handWrittenSqlWithTenantPredicateRuns() {
        UUID tenant = UUID.randomUUID();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM greeting WHERE tenant_id = ?")
                        .param(UuidBytes.toBytes(tenant))
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void platformScopeAllowsAnAuditedCrossTenantQuery() {
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("test: usage rollup")) {
            assertThatCode(() -> jdbc.sql("SELECT tenant_id, COUNT(*) FROM greeting GROUP BY tenant_id")
                            .query()
                            .listOfRows())
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void hibernateEntityUpdateAndDeleteStillWork() {
        try (TenantContext.Scope ignored = TenantContext.bind(UUID.randomUUID(), null, null)) {
            UUID id = tx.execute(s -> greetings.save(new Greeting("before")).getId());
            tx.executeWithoutResult(s -> greetings.findById(id).orElseThrow().changeMessage("after"));
            assertThat(greetings.findById(id).orElseThrow().getMessage()).isEqualTo("after");
            tx.executeWithoutResult(s -> greetings.deleteById(id));
            assertThat(greetings.findById(id)).isEmpty();
        }
    }

    private void drain() {
        while (relay.publishPending() > 0) {
            // keep going until the outbox has nothing due
        }
    }

    private List<EventEnvelope> sentFor(UUID aggregateId) {
        return broker.sent().stream()
                .filter(e -> aggregateId.equals(e.aggregateId()))
                .toList();
    }

    private List<EventEnvelope> sentFor(UUID aggregateId, String type) {
        return sentFor(aggregateId).stream().filter(e -> e.type().equals(type)).toList();
    }
}
