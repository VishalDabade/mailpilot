package com.mailpilot.common.events.testapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.events.outbox.OutboxDispatcher;
import com.mailpilot.common.events.testapp.EventsTestApplication.FlakyHandler;
import com.mailpilot.common.events.testapp.EventsTestApplication.NoTransactionHandler;
import com.mailpilot.common.events.testapp.EventsTestApplication.Payload;
import com.mailpilot.common.events.testapp.EventsTestApplication.RecordingHandler;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Outbox acceptance criteria, against a real PostgreSQL. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_events_test",
            "mailpilot.service-prefix=evtest",
            "mailpilot.events.create-schema=true",
            "mailpilot.events.dispatcher-enabled=false", // tests drive the dispatcher directly
            "mailpilot.events.max-attempts=3",
            "mailpilot.events.initial-backoff=0s",
            "spring.application.name=events-test",
        })
class OutboxIntegrationTest {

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
    private FlakyHandler flaky;

    @Autowired
    private NoTransactionHandler noTransaction;

    @BeforeEach
    void reset() {
        jdbc.update("delete from evtest_outbox_event");
        jdbc.update("delete from evtest_processed_event");
        recording.seen.clear();
        flaky.calls.clear();
        flaky.failTimes = 0;
    }

    private UUID publish(String type) {
        return tx.execute(s -> events.publish(type, "thing/1", new Payload("x", 7)));
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.queryForMap(
                "select status, attempts, source, event_type, payload ->> 'name' as name,"
                        + " last_error from evtest_outbox_event where id = ?",
                id);
    }

    @Test
    void publishedEventIsStoredPendingWithEnvelopeFields() {
        UUID id = publish("test.thing.created.v1");

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("source")).isEqualTo("events-test");
        assertThat(row.get("name")).isEqualTo("x");
        assertThat(id.version()).isEqualTo(7);
    }

    @Test
    void rolledBackTransactionLeavesNoEvent() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                    events.publish("test.thing.created.v1", "thing/1", new Payload("lost", 1));
                    throw new IllegalStateException("business failure");
                }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.queryForObject("select count(*) from evtest_outbox_event", Integer.class))
                .isZero();
    }

    @Test
    void publishingOutsideATransactionIsRefused() {
        assertThatThrownBy(() -> events.publish("test.thing.created.v1", "thing/1", Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inside the transaction");
    }

    @Test
    void invalidEventTypesAreRejected() {
        assertThatThrownBy(() -> tx.execute(s -> events.publish("ContactCreated", "x/1", Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tx.execute(s -> events.publish("audience.contact.created", "x/1", Map.of())))
                .as("version suffix required")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aHandlerThatWritesNothingRunsWithoutATransactionAndOnlyOnce() {
        noTransaction.transactionOpen.clear();
        UUID id = publish("plain.thing.created.v1");

        assertThat(dispatcher.dispatchOnce()).isEqualTo(1);
        assertThat(noTransaction.transactionOpen)
                .as("no database connection held while it runs")
                .containsExactly(false);
        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject(
                        "select count(*) from evtest_processed_event where handler = 'no-transaction' and event_id = ?",
                        Integer.class,
                        id))
                .isEqualTo(1);

        // offered again: already done, not run again
        jdbc.update("update evtest_outbox_event set status = 'PENDING' where id = ?", id);
        dispatcher.dispatchOnce();
        assertThat(noTransaction.transactionOpen).hasSize(1);
    }

    @Test
    void dispatcherDeliversToHandler() {
        UUID id = publish("test.thing.created.v1");

        assertThat(dispatcher.dispatchOnce()).isEqualTo(1);

        assertThat(recording.seen).singleElement().satisfies(seen -> {
            assertThat(seen.eventId()).isEqualTo(id);
            assertThat(seen.payloadName()).isEqualTo("x");
        });
        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
    }

    @Test
    void eventsWithoutHandlersAreMarkedDelivered() {
        UUID id = publish("other.thing.created.v1");

        dispatcher.dispatchOnce();

        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
        assertThat(recording.seen).isEmpty();
    }

    @Test
    void failingHandlerIsRetriedAndSucceedsLater() {
        flaky.failTimes = 1;
        UUID id = publish("test.thing.flaky.v1");

        dispatcher.dispatchOnce();
        Map<String, Object> afterFailure = row(id);
        assertThat(afterFailure.get("status")).isEqualTo("PENDING");
        assertThat(afterFailure.get("attempts")).isEqualTo(1);
        assertThat((String) afterFailure.get("last_error")).contains("flaky").contains("simulated failure 1");

        dispatcher.dispatchOnce();
        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
        assertThat(recording.seen)
                .as("the handler that succeeded the first time is not run again")
                .hasSize(1);
    }

    @Test
    void handlerNeverRunsTwiceForTheSameEvent() {
        UUID id = publish("test.thing.created.v1");
        dispatcher.dispatchOnce();

        jdbc.update("update evtest_outbox_event set status = 'PENDING' where id = ?", id);
        dispatcher.dispatchOnce();

        assertThat(recording.seen).hasSize(1);
        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
    }

    @Test
    void eventBecomesDeadAfterMaxAttemptsAndCanBeRetried() {
        flaky.failTimes = 100;
        UUID id = publish("test.thing.flaky.v1");

        for (int i = 0; i < 3; i++) {
            dispatcher.dispatchOnce();
        }
        assertThat(row(id).get("status")).isEqualTo("DEAD");
        assertThat(row(id).get("attempts")).isEqualTo(3);
        assertThat(dispatcher.dispatchOnce())
                .as("dead events are not picked up")
                .isZero();

        flaky.failTimes = 0;
        assertThat(dispatcher.retryDead(id)).isTrue();
        dispatcher.dispatchOnce();
        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
    }

    @Test
    void concurrentDispatchersDeliverEachEventExactlyOnce() throws Exception {
        for (int i = 0; i < 40; i++) {
            publish("test.thing.created.v1");
        }

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<Integer> drain = () -> {
                int total = 0;
                int n;
                while ((n = dispatcher.dispatchOnce()) > 0) {
                    total += n;
                }
                return total;
            };
            int claimed = 0;
            for (Future<Integer> f : pool.invokeAll(java.util.List.of(drain, drain, drain, drain))) {
                claimed += f.get();
            }
            assertThat(claimed).isEqualTo(40);
        } finally {
            pool.shutdown();
        }

        assertThat(recording.seen).hasSize(40);
        assertThat(recording.seen.stream().map(s -> s.eventId()).distinct()).hasSize(40);
        assertThat(jdbc.queryForObject(
                        "select count(*) from evtest_outbox_event where status <> 'DELIVERED'", Integer.class))
                .isZero();
    }

    @Test
    void expiredLeaseIsReclaimedAfterAWorkerCrash() {
        UUID id = publish("test.thing.created.v1");
        jdbc.update(
                "update evtest_outbox_event set status = 'PROCESSING', locked_until = now() - interval '1 minute'"
                        + " where id = ?",
                id);

        assertThat(dispatcher.dispatchOnce()).isEqualTo(1);
        assertThat(row(id).get("status")).isEqualTo("DELIVERED");
    }
}
