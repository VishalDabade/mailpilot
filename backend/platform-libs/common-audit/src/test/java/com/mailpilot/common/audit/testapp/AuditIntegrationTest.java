package com.mailpilot.common.audit.testapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.audit.testapp.AuditTestApplication.CapturingPublisher;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

/** Audit acceptance criteria, against a real PostgreSQL. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_audit_test",
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "mailpilot.service-prefix=audtest",
            "mailpilot.events.create-schema=true",
            "mailpilot.events.dispatcher-enabled=false",
        })
class AuditIntegrationTest {

    private static final UUID ALICE = UUID.fromString("0193f2c4-0000-7000-8000-00000000a11c");

    @Autowired
    private ContactRepository contacts;

    @Autowired
    private CatalogItemRepository catalog;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private CapturingPublisher audit;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void auditEventsAreStoredInTheOutboxInTheSameTransaction() {
        Contact p = createPriya();

        java.util.Map<String, Object> row = jdbc.queryForMap(
                "select event_type, subject, actor_id::text as actor,"
                        + " payload ->> 'action' as action,"
                        + " payload -> 'changes' -> 'phone' ->> 'after' as phone"
                        + " from audtest_outbox_event where subject = ?",
                "contact/" + p.getId());
        assertThat(row.get("event_type")).isEqualTo("audit.entity.changed.v1");
        assertThat(row.get("actor")).isEqualTo(ALICE.toString());
        assertThat(row.get("action")).isEqualTo("CREATE");
        assertThat(row.get("phone")).as("sensitive value masked in storage too").isEqualTo("***");
    }

    @Test
    void pausedAuditWritesNoEventsForBulkWork() {
        audit.clear();
        Contact bulk = com.mailpilot.common.audit.event.AuditPause.during(
                () -> asAlice(() -> contacts.save(new Contact("Bulk", "bulk@example.com", null, null))));
        assertThat(bulk.getCreatedBy()).isEqualTo(ALICE);
        assertThat(com.mailpilot.common.audit.event.AuditPause.active()).isFalse();
        assertThat(audit.events()).isEmpty();

        createPriya();
        assertThat(audit.events()).isNotEmpty();
    }

    @Test
    void rolledBackChangeLeavesNoAuditRecord() {
        Throwable thrown = catchThrowable(() -> asAlice(() -> {
            contacts.save(new Contact("Ghost", "ghost@example.com", null, null));
            contacts.flush();
            throw new IllegalStateException("business rule failed after the write");
        }));

        assertThat(thrown).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audtest_outbox_event"
                                + " where payload -> 'changes' -> 'name' ->> 'after' = 'Ghost'",
                        Integer.class))
                .isZero();
    }

    @BeforeEach
    void reset() {
        audit.clear();
    }

    /** Runs as actor Alice. */
    private <T> T asAlice(java.util.function.Supplier<T> work) {
        return ActorContext.getAs(ALICE, () -> tx.execute(s -> work.get()));
    }

    private Contact createPriya() {
        return asAlice(() ->
                contacts.save(new Contact("Priya", "priya@example.com", "+919812345678", new BigDecimal("1200000"))));
    }

    @Test
    void createFillsAuditFieldsAndVersionZero() {
        Instant before = Instant.now().minusSeconds(1);

        Contact p = createPriya();

        assertThat(p.getId().version()).as("UUIDv7").isEqualTo(7);
        assertThat(p.getCreatedBy()).isEqualTo(ALICE);
        assertThat(p.getUpdatedBy()).isEqualTo(ALICE);
        assertThat(p.getCreatedAt()).isAfter(before);
        assertThat(p.getVersion()).isZero();
    }

    @Test
    void createEventListsFieldsWithSensitiveOnesMasked() {
        Contact p = createPriya();

        AuditEvent event = audit.events().getLast();
        assertThat(event.action()).isEqualTo(AuditAction.CREATE);
        assertThat(event.entityType()).isEqualTo("Contact");
        assertThat(event.entityId()).isEqualTo(p.getId().toString());
        assertThat(event.actorId()).isEqualTo(ALICE);
        assertThat(event.changes()).containsEntry("name", new FieldChange(null, "Priya"));
        assertThat(event.changes()).containsEntry("phone", new FieldChange(null, "***"));
        assertThat(event.changes()).containsEntry("lifetimeValue", new FieldChange(null, "***"));
        assertThat(event.changes()).doesNotContainKeys("version", "createdAt", "updatedBy");
        assertThat(event.toString()).doesNotContain("+919812345678").doesNotContain("1200000");
    }

    @Test
    void updateEventContainsOnlyChangedFields() {
        Contact p = createPriya();
        audit.clear();

        asAlice(() -> {
            Contact loaded = contacts.findById(p.getId()).orElseThrow();
            loaded.setEmail("priya.s@example.com");
            loaded.setPhone("+919800000000");
            return null;
        });

        AuditEvent event = audit.events().getLast();
        assertThat(event.action()).isEqualTo(AuditAction.UPDATE);
        assertThat(event.changes()).containsOnlyKeys("email", "phone");
        assertThat(event.changes().get("email")).isEqualTo(new FieldChange("priya@example.com", "priya.s@example.com"));
        assertThat(event.changes().get("phone")).isEqualTo(new FieldChange("***", "***"));
    }

    @Test
    void notAuditedFieldsAloneProduceNoEventAndAreLeftOutOfOthers() {
        Contact p = createPriya();
        audit.clear();

        asAlice(() -> {
            contacts.findById(p.getId()).orElseThrow().setLastOpenedAt(java.time.Instant.now());
            return null;
        });
        assertThat(audit.events()).isEmpty();

        asAlice(() -> {
            Contact loaded = contacts.findById(p.getId()).orElseThrow();
            loaded.setLastOpenedAt(java.time.Instant.now().plusSeconds(60));
            loaded.setEmail("p@example.com");
            return null;
        });
        assertThat(audit.events().getLast().changes()).containsOnlyKeys("email");
    }

    @Test
    void theActorNameFromTheLoginTokenIsRecorded() {
        Contact p = createPriya();
        audit.clear();
        try (var actor = com.mailpilot.common.audit.actor.ActorContext.bind(UUID.randomUUID(), "Alice Admin")) {
            tx.executeWithoutResult(
                    s -> contacts.findById(p.getId()).orElseThrow().setName("Priya S"));
        }
        assertThat(audit.events().getLast().actorName()).isEqualTo("Alice Admin");
    }

    @Test
    void savingWithoutChangesProducesNoEvent() {
        Contact p = createPriya();
        audit.clear();

        asAlice(() -> contacts.findById(p.getId()).orElseThrow());

        assertThat(audit.events()).isEmpty();
    }

    @Test
    void concurrentEditsConflict() {
        Contact p = createPriya();
        Contact copyOne = asAlice(() -> contacts.findById(p.getId()).orElseThrow());
        Contact copyTwo = asAlice(() -> contacts.findById(p.getId()).orElseThrow());

        copyOne.setName("Priya S");
        asAlice(() -> contacts.save(copyOne));
        copyTwo.setName("Priya Sharma");
        Throwable thrown = catchThrowable(() -> asAlice(() -> contacts.save(copyTwo)));

        assertThat(thrown).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(asAlice(() -> contacts.findById(p.getId()).orElseThrow().getName()))
                .isEqualTo("Priya S");
    }

    @Test
    void softDeleteHidesRowButKeepsIt() {
        Contact p = createPriya();
        audit.clear();

        asAlice(() -> {
            contacts.findById(p.getId()).orElseThrow().markDeleted(Instant.now());
            return null;
        });

        assertThat(audit.events().getLast().action()).isEqualTo(AuditAction.SOFT_DELETE);
        assertThat(asAlice(() -> contacts.findById(p.getId())))
                .as("hidden from normal queries")
                .isEmpty();
        assertThat(asAlice(() -> contacts.countDeleted())).as("still stored").isEqualTo(1);
    }

    @Test
    void hardDeleteOfSoftDeletableIsRefused() {
        Contact p = createPriya();

        Throwable thrown = catchThrowable(() -> asAlice(() -> {
            contacts.delete(contacts.findById(p.getId()).orElseThrow());
            contacts.flush();
            return null;
        }));

        assertThat(thrown).hasStackTraceContaining("use markDeleted()");
        assertThat(asAlice(() -> contacts.findById(p.getId()))).isPresent();
    }

    @Test
    void plainEntityIsAuditedAndCanBeHardDeleted() {
        CatalogItem item =
                ActorContext.getAs(ALICE, () -> tx.execute(s -> catalog.save(new CatalogItem("NEWSLETTER"))));
        tx.executeWithoutResult(s -> catalog.deleteById(item.getId()));

        assertThat(audit.events())
                .extracting(AuditEvent::action)
                .containsExactly(AuditAction.CREATE, AuditAction.DELETE);
        assertThat(audit.events().getLast().actorId())
                .as("delete ran with no actor set")
                .isEqualTo(ActorContext.SYSTEM);
        assertThat(audit.events().getLast().changes()).containsEntry("code", new FieldChange("NEWSLETTER", null));
    }
}
