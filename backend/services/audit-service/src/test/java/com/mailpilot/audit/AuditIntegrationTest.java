package com.mailpilot.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Module 36.2 on real MySQL: ingestion, isolation, staff anonymity, search, append-only. */
@MailPilotIntegrationTest
class AuditIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    JdbcClient jdbc;

    private static final String STAFF = TestJwt.platformUser()
            .roles("PLATFORM_OPERATOR")
            .perms("platform.tenant.view", "platform.audit.view")
            .bearer();

    private static String admin(UUID tenant) {
        return TestJwt.tenantUser(tenant)
                .roles("TENANT_ADMIN")
                .perms("audit.view")
                .bearer();
    }

    private EventEnvelope event(
            UUID tenant, UUID actor, String actorType, String actorName, String action, Instant at) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("action", action);
        payload.put("entityType", "UserAccount");
        payload.put("entityId", UUID.randomUUID().toString());
        payload.put("actorType", actorType);
        payload.put("actorName", actorName);
        payload.put("ip", "10.0.0.7");
        payload.put("userAgent", "JUnit");
        payload.put("changes", Map.of("email", "a***@acme.test", "status", Map.of("from", "ACTIVE", "to", "DISABLED")));
        return new EventEnvelope(
                UuidV7.next(),
                "AuditableActionPerformed",
                1,
                at,
                "UserAccount",
                UUID.randomUUID(),
                tenant,
                null,
                actor,
                "trace-audit",
                json.valueToTree(payload));
    }

    private EventEnvelope event(UUID tenant, String action) {
        return event(tenant, UUID.randomUUID(), "TENANT", "Olivia Owner", action, Instant.now());
    }

    private long rows(UUID id) {
        return jdbc.sql("SELECT COUNT(*) FROM audit_event WHERE tenant_id IS NOT NULL AND id = ?")
                .param(UuidBytes.toBytes(id))
                .query(Long.class)
                .single();
    }

    @Test
    void eachEventIsStoredOnceAndCategorised() throws Exception {
        UUID tenant = UuidV7.next();
        EventEnvelope e = event(tenant, "identity.user.roles_changed");
        assertThat(dispatcher.dispatch(e)).isEqualTo(1);
        assertThat(dispatcher.dispatch(e)).as("redelivery is ignored").isZero();
        assertThat(rows(e.eventId())).isEqualTo(1);

        mvc.perform(get("/api/v1/audit/events/" + e.eventId()).header("Authorization", admin(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value("PERMISSIONS"))
                .andExpect(jsonPath("$.data.actorName").value("Olivia Owner"))
                .andExpect(jsonPath("$.data.ip").value("10.0.0.7"))
                .andExpect(jsonPath("$.data.changes.status.to").value("DISABLED"))
                .andExpect(jsonPath("$.data.traceId").value("trace-audit"));
    }

    @Test
    void companiesSeeOnlyTheirOwnRecords() throws Exception {
        UUID mine = UuidV7.next();
        UUID theirs = UuidV7.next();
        dispatcher.dispatch(event(mine, "identity.user.invited"));
        EventEnvelope other = event(theirs, "identity.user.invited");
        dispatcher.dispatch(other);
        dispatcher.dispatch(event(null, "platform.plan.updated"));

        mvc.perform(get("/api/v1/audit/events").header("Authorization", admin(mine)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].tenantId").value(mine.toString()));
        mvc.perform(get("/api/v1/audit/events/" + other.eventId()).header("Authorization", admin(mine)))
                .andExpect(status().isNotFound());

        // Without audit.view, and never the console endpoints.
        mvc.perform(get("/api/v1/audit/events")
                        .header(
                                "Authorization",
                                TestJwt.tenantUser(mine).perms("user.view").bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/audit/admin/events")
                        .header(
                                "Authorization",
                                TestJwt.tenantUser(mine)
                                        .perms("audit.view", "platform.audit.view")
                                        .bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/audit/events")).andExpect(status().isUnauthorized());
    }

    @Test
    void mailPilotStaffStayAnonymousToCompanies() throws Exception {
        UUID tenant = UuidV7.next();
        UUID operator = UUID.randomUUID();
        EventEnvelope suspended =
                event(tenant, operator, "PLATFORM", "Sam Operator", "platform.tenant.suspended", Instant.now());
        dispatcher.dispatch(suspended);

        mvc.perform(get("/api/v1/audit/events").header("Authorization", admin(tenant)))
                .andExpect(jsonPath("$.data[0].actorName").value("MailPilot staff"))
                .andExpect(jsonPath("$.data[0].actorId").doesNotExist())
                .andExpect(jsonPath("$.data[0].ip").doesNotExist())
                .andExpect(jsonPath("$.data[0].userAgent").doesNotExist())
                .andExpect(jsonPath("$.data[0].category").value("COMPANY"));
        mvc.perform(get("/api/v1/audit/admin/events/" + suspended.eventId()).header("Authorization", STAFF))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actorName").value("Sam Operator"))
                .andExpect(jsonPath("$.data.actorId").value(operator.toString()));
    }

    @Test
    void searchFiltersByCategoryPersonActionAndTime() throws Exception {
        UUID tenant = UuidV7.next();
        UUID olivia = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        dispatcher.dispatch(
                event(tenant, olivia, "TENANT", "Olivia", "identity.role.created", now.minus(3, ChronoUnit.DAYS)));
        dispatcher.dispatch(
                event(tenant, olivia, "TENANT", "Olivia", "identity.user.invited", now.minus(1, ChronoUnit.DAYS)));
        dispatcher.dispatch(event(tenant, UUID.randomUUID(), "TENANT", "Ivan", "platform.workspace.created", now));
        String bearer = admin(tenant);

        mvc.perform(get("/api/v1/audit/events").param("category", "PERMISSIONS").header("Authorization", bearer))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].action").value("identity.role.created"));
        mvc.perform(get("/api/v1/audit/events")
                        .param("actorId", olivia.toString())
                        .header("Authorization", bearer))
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[*].actorName", everyItem(is("Olivia"))))
                .andExpect(jsonPath("$.data[0].action").value("identity.user.invited")); // newest first
        mvc.perform(get("/api/v1/audit/events")
                        .param("action", "platform.workspace")
                        .header("Authorization", bearer))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].category").value("CONFIGURATION"));
        mvc.perform(get("/api/v1/audit/events")
                        .param("from", now.minus(2, ChronoUnit.DAYS).toString())
                        .param("to", now.minus(1, ChronoUnit.HOURS).toString())
                        .header("Authorization", bearer))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].action").value("identity.user.invited"));
        mvc.perform(get("/api/v1/audit/events")
                        .param("size", "2")
                        .param("page", "1")
                        .header("Authorization", bearer))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.meta.totalElements").value(3));

        mvc.perform(get("/api/v1/audit/events").param("category", "NOPE").header("Authorization", bearer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/v1/audit/events").param("action", "x' OR 1=1 --").header("Authorization", bearer))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/audit/events")
                        .param("from", now.toString())
                        .param("to", now.minus(1, ChronoUnit.DAYS).toString())
                        .header("Authorization", bearer))
                .andExpect(status().isBadRequest());
    }

    @Test
    void staffSearchOneCompanyOrPlatformWideActions() throws Exception {
        UUID tenant = UuidV7.next();
        dispatcher.dispatch(event(tenant, "identity.user.invited"));
        dispatcher.dispatch(event(UuidV7.next(), "identity.user.invited"));
        EventEnvelope plan = event(null, UUID.randomUUID(), "PLATFORM", "Sam", "platform.plan.updated", Instant.now());
        dispatcher.dispatch(plan);

        mvc.perform(get("/api/v1/audit/admin/events")
                        .param("tenantId", tenant.toString())
                        .header("Authorization", STAFF))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].tenantId").value(tenant.toString()));
        mvc.perform(get("/api/v1/audit/admin/events")
                        .param("platformOnly", "true")
                        .param("action", "platform.plan.updated")
                        .header("Authorization", STAFF))
                .andExpect(jsonPath("$.data[*].tenantId", everyItem(is((Object) null))))
                .andExpect(jsonPath("$.data[0].id").value(plan.eventId().toString()))
                .andExpect(jsonPath("$.data[0].category").value("SUBSCRIPTION"));
        mvc.perform(get("/api/v1/audit/admin/events")
                        .header(
                                "Authorization",
                                TestJwt.platformUser()
                                        .perms("platform.tenant.view")
                                        .bearer()))
                .andExpect(status().isForbidden());
    }

    @Test
    void recordsCannotBeChangedAndBrokenEventsAreSkipped() {
        UUID tenant = UuidV7.next();
        EventEnvelope e = event(tenant, "identity.user.invited");
        dispatcher.dispatch(e);
        assertThatThrownBy(() -> jdbc.sql("UPDATE audit_event SET action = 'x.y.z' WHERE tenant_id = ? AND id = ?")
                        .params(UuidBytes.toBytes(tenant), UuidBytes.toBytes(e.eventId()))
                        .update())
                .hasMessageContaining("append-only");

        EventEnvelope broken = new EventEnvelope(
                UuidV7.next(),
                "AuditableActionPerformed",
                1,
                Instant.now(),
                "X",
                null,
                tenant,
                null,
                null,
                null,
                json.valueToTree(Map.of("entityType", "X")));
        assertThat(dispatcher.dispatch(broken)).isEqualTo(1);
        assertThat(rows(broken.eventId())).isZero();
    }
}
