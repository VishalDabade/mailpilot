package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.http.EventSignature;
import com.mailpilot.common.events.outbox.OutboxDispatcher;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.platform.audit.application.AuditLogService;
import com.mailpilot.platform.audit.application.AuditViews.Change;
import com.mailpilot.platform.audit.application.AuditViews.Incoming;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/** The audit log (F-05): events in from every service, stored once, found, exported, never rewritten. */
class AuditLogIntegrationTest extends PlatformIntegrationTest {

    private static final String LOG = "/api/v1/platform/audit-log";
    private static final String IDENTITY_SECRET = "local-dev-identity-events-secret";

    @Autowired
    private OutboxDispatcher dispatcher;

    @Autowired
    private AuditLogService audit;

    private final TestJwt.Builder admin = TestJwt.user().name("Asha Admin").perms("audit.log.view", "audit.log.export");

    private String adminToken() {
        return admin.bearer();
    }

    /** An audit event as identity-service sends it, signed with the shared secret. */
    private String identityEvent(UUID eventId, String entityId, Map<String, Object> changes) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventId", eventId);
        data.put("action", "UPDATE");
        data.put("entityType", "UserAccount");
        data.put("entityId", entityId);
        data.put("actorId", "0193f2c4-0000-7000-8000-000000000001");
        data.put("traceId", "trace-identity");
        data.put("occurredAt", "2026-12-14T08:00:00Z");
        data.put("changes", changes);
        data.put("actorName", "Super Admin");
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", UuidV7.generate());
        envelope.put("type", "audit.entity.changed.v1");
        envelope.put("source", "identity-service");
        envelope.put("subject", "useraccount/" + entityId);
        envelope.put("time", "2026-12-14T08:00:00Z");
        envelope.put("actorId", "0193f2c4-0000-7000-8000-000000000001");
        envelope.put("data", data);
        return json.writeValueAsString(envelope);
    }

    private JsonNode push(String body, int status) throws Exception {
        long now = Instant.now().getEpochSecond();
        return call(
                post("/internal/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(EventSignature.SOURCE_HEADER, "identity-service")
                        .header(EventSignature.TIMESTAMP_HEADER, Long.toString(now))
                        .header(EventSignature.SIGNATURE_HEADER, EventSignature.sign(IDENTITY_SECRET, now, body))
                        .content(body),
                status);
    }

    private JsonNode find(String filter) throws Exception {
        return call(get(LOG).param("filter", filter).header("Authorization", adminToken()), 200);
    }

    private void record(String entityId, String action, UUID actor, String actorName, Instant at, Change... changes) {
        audit.record(new Incoming(
                UuidV7.generate(),
                at,
                "test-service",
                action,
                "Contact",
                entityId,
                actor,
                actorName,
                null,
                List.of(changes)));
    }

    @Test
    void anEventFromIdentityLandsInTheLogOnceWithSecretsHidden() throws Exception {
        String user = UUID.randomUUID().toString();
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("name", Map.of("before", "Asha", "after", "Asha Rao"));
        changes.put("passwordHash", Map.of("before", "$2a$10$old", "after", "$2a$10$new"));
        String body = identityEvent(UuidV7.generate(), user, changes);

        assertThat(push(body, 202).path("data").path("duplicate").asBoolean()).isFalse();
        assertThat(push(body, 202).path("data").path("duplicate").asBoolean()).isTrue();
        dispatcher.dispatchOnce();
        dispatcher.dispatchOnce();

        JsonNode page = find("entityId:eq:" + user);
        assertThat(page.path("meta").path("totalElements").asInt()).isEqualTo(1);
        JsonNode entry = page.path("data").get(0);
        assertThat(entry.path("source").asText()).isEqualTo("identity-service");
        assertThat(entry.path("action").asText()).isEqualTo("UPDATE");
        assertThat(entry.path("actorName").asText()).isEqualTo("Super Admin");
        assertThat(entry.path("traceId").asText()).isEqualTo("trace-identity");
        assertThat(entry.path("changes").toString())
                .contains("Asha Rao")
                .contains("***")
                .doesNotContain("$2a$10$");

        JsonNode one = call(get(LOG + "/" + entry.path("id").asText()).header("Authorization", adminToken()), 200);
        assertThat(one.path("data").path("entityId").asText()).isEqualTo(user);
    }

    @Test
    void eventsWithoutTheSendersSignatureAreRefused() throws Exception {
        String body = identityEvent(UuidV7.generate(), UUID.randomUUID().toString(), Map.of());
        long now = Instant.now().getEpochSecond();
        call(
                post("/internal/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(EventSignature.SOURCE_HEADER, "identity-service")
                        .header(EventSignature.TIMESTAMP_HEADER, Long.toString(now))
                        .header(
                                EventSignature.SIGNATURE_HEADER,
                                EventSignature.sign("not-the-shared-secret", now, body))
                        .content(body),
                401);
        call(post("/internal/events").contentType(MediaType.APPLICATION_JSON).content(body), 401);
    }

    @Test
    void thisServicesOwnChangesAreInTheLogWithWhoMadeThem() throws Exception {
        TestJwt.Builder editor =
                TestJwt.user().name("Ravi Editor").perms("settings.company.view", "settings.company.update");
        JsonNode company = call(get("/api/v1/platform/company").header("Authorization", editor.bearer()), 200)
                .path("data");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", company.path("version").asLong());
        body.put("name", "Audited Company " + UUID.randomUUID().toString().substring(0, 8));
        body.put(
                "display",
                Map.of("timeZone", "UTC", "language", "en-GB", "dateFormat", "YYYY_MM_DD", "timeFormat", "H24"));
        call(withJson(put("/api/v1/platform/company"), body).header("Authorization", editor.bearer()), 200);
        dispatcher.dispatchOnce();

        JsonNode page = find("actorId:eq:" + editor.userId());
        assertThat(page.path("data")).isNotEmpty();
        JsonNode entry = page.path("data").get(0);
        assertThat(entry.path("entityType").asText()).isEqualTo("CompanySettings");
        assertThat(entry.path("source").asText()).isEqualTo("platform-service");
        assertThat(entry.path("actorName").asText()).isEqualTo("Ravi Editor");
        assertThat(entry.path("changes").toString()).contains((String) body.get("name"));
    }

    @Test
    void filtersAndSearchNarrowTheLogOnTheServer() throws Exception {
        String contact = UUID.randomUUID().toString();
        UUID meera = UUID.randomUUID();
        Instant now = Instant.now();
        record(contact, "CREATE", meera, "Meera Iyer", now.minus(Duration.ofDays(3)), new Change("email", null, "a@x"));
        record(
                contact,
                "UPDATE",
                meera,
                "Meera Iyer",
                now.minus(Duration.ofDays(1)),
                new Change("email", "a@x", "b@x"));
        record(contact, "DELETE", UUID.randomUUID(), "Other Person", now, new Change("email", "b@x", null));

        assertThat(find("entityId:eq:" + contact)
                        .path("meta")
                        .path("totalElements")
                        .asInt())
                .isEqualTo(3);
        JsonNode updates = call(
                get(LOG).param("filter", "entityId:eq:" + contact, "action:in:UPDATE,DELETE", "actorId:eq:" + meera)
                        .header("Authorization", adminToken()),
                200);
        assertThat(updates.path("data")).hasSize(1);
        assertThat(updates.path("data").get(0).path("action").asText()).isEqualTo("UPDATE");

        JsonNode recent = call(
                get(LOG).param("filter", "entityId:eq:" + contact, "occurredAt:gte:" + now.minus(Duration.ofDays(2)))
                        .header("Authorization", adminToken()),
                200);
        assertThat(recent.path("data")).hasSize(2);
        assertThat(recent.path("data").get(0).path("action").asText()).isEqualTo("DELETE"); // newest first

        JsonNode byName = call(
                get(LOG).param("filter", "entityId:eq:" + contact)
                        .param("q", "meera")
                        .header("Authorization", adminToken()),
                200);
        assertThat(byName.path("data")).hasSize(2);

        JsonNode options = call(get(LOG + "/filters").header("Authorization", adminToken()), 200);
        assertThat(options.path("data").path("entityTypes").toString()).contains("Contact");
        assertThat(options.path("data").path("actors").toString()).contains("Meera Iyer");

        call(get(LOG).param("filter", "action:eq:SHRED").header("Authorization", adminToken()), 400);
        call(get(LOG).param("filter", "occurredAt:gte:yesterday").header("Authorization", adminToken()), 400);
        call(get(LOG).param("filter", "changes:eq:x").header("Authorization", adminToken()), 400);
    }

    @Test
    void theLogNeedsItsPermissions() throws Exception {
        call(get(LOG), 401);
        String outsider = TestJwt.user().perms("settings.company.view").bearer();
        call(get(LOG).header("Authorization", outsider), 403);
        call(get(LOG + "/filters").header("Authorization", outsider), 403);
        String viewer = TestJwt.user().perms("audit.log.view").bearer();
        call(get(LOG).header("Authorization", viewer), 200);
        call(get(LOG + "/export").header("Authorization", viewer), 403);
        call(get(LOG + "/" + UUID.randomUUID()).header("Authorization", viewer), 404);
    }

    @Test
    void anExportIsASafeCsvAndIsItselfRecorded() throws Exception {
        String contact = UUID.randomUUID().toString();
        record(
                contact,
                "UPDATE",
                UUID.randomUUID(),
                "=HYPERLINK(\"x\")",
                Instant.now(),
                new Change("note", "a, b", "c"));

        MvcResult result = mvc.perform(get(LOG + "/export")
                        .param("filter", "entityId:eq:" + contact)
                        .header("Authorization", adminToken()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Content-Disposition")).contains("attachment", ".csv");
        String csv = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv.lines().toList()).hasSize(2);
        assertThat(csv).contains("Time (UTC),Person,Person id,Action");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"x\"\")\""); // never runs as a formula
        assertThat(csv).contains("\"note: a, b → c\"");

        JsonNode exports = call(
                get(LOG).param("filter", "action:eq:EXPORT", "actorId:eq:" + admin.userId())
                        .header("Authorization", adminToken()),
                200);
        assertThat(exports.path("data")).hasSize(1);
        assertThat(exports.path("data").get(0).path("changes").toString())
                .contains("entityId")
                .contains(contact)
                .contains("rows");
    }

    @Test
    void entriesCannotBeRewrittenAndLeaveOnlyAfterTheRetentionPeriod() throws Exception {
        String recent = UUID.randomUUID().toString();
        String old = UUID.randomUUID().toString();
        record(recent, "UPDATE", UUID.randomUUID(), "Someone", Instant.now(), new Change("a", 1, 2));
        record(
                old,
                "UPDATE",
                UUID.randomUUID(),
                "Someone",
                Instant.now().minus(Duration.ofDays(800)),
                new Change("a", 1, 2));

        assertThatThrownBy(
                        () -> jdbc.update("update audit_entry set actor_name = 'Forged' where entity_id = ?", recent))
                .hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("delete from audit_entry where entity_id = ?", recent))
                .hasMessageContaining("cannot be removed");

        assertThat(audit.removeOld()).isGreaterThanOrEqualTo(1);
        assertThat(find("entityId:eq:" + old).path("data")).isEmpty();
        assertThat(find("entityId:eq:" + recent).path("data")).hasSize(1);
    }
}
