package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.platform.subscription.application.EntitlementsPublisher;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Entitlements and usage against plan limits (modules 5.6, 2.5) on real MySQL. */
@MailPilotIntegrationTest
class UsageIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EntitlementsPublisher entitlements;

    private static final String OPERATOR = TestJwt.platformUser()
            .roles("PLATFORM_OPERATOR")
            .perms("platform.tenant.view", "platform.tenant.manage", "platform.plan.manage")
            .bearer();

    private UUID provisioned(String company) {
        UUID tenant = UuidV7.next();
        UUID owner = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "tenantId",
                tenant.toString(),
                "companyName",
                company,
                "ownerUserId",
                owner.toString(),
                "timeZone",
                "Asia/Kolkata",
                "locale",
                "en");
        assertThat(dispatcher.dispatch(new EventEnvelope(
                        UuidV7.next(),
                        PlatformEvents.TENANT_SIGNUP_REQUESTED,
                        1,
                        Instant.now(),
                        "Tenant",
                        tenant,
                        tenant,
                        null,
                        owner,
                        "trace-console",
                        json.valueToTree(payload))))
                .isEqualTo(1);
        return tenant;
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private List<String> outbox(UUID tenant, String type) {
        return jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = ? ORDER BY occurred_at")
                .params(UuidBytes.toBytes(tenant), type)
                .query(String.class)
                .list();
    }

    private static String code() {
        return "U"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    private String plan(int emails, String enforcement) {
        return """
                {"code":"%s","name":"Usage plan","description":"Test","tier":"GROWTH",
                 "billingInterval":"MONTHLY","price":999.00,"currency":"INR","publicPlan":false,
                 "limits":[{"metric":"EMAILS_PER_CYCLE","value":%d,"enforcement":"%s"},
                           {"metric":"USERS","value":5,"enforcement":"HARD"}],
                 "features":{"automation":true,"forms":false}}"""
                .formatted(code(), emails, enforcement);
    }

    /** A company moved to a fresh plan; returns the plan id. */
    private UUID onPlan(UUID tenant, String planJson) throws Exception {
        UUID planId = UUID.fromString(body(mvc.perform(post("/api/v1/platform/admin/plans")
                                .header("Authorization", OPERATOR)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(planJson))
                        .andExpect(status().isCreated())
                        .andReturn())
                .get("id")
                .asText());
        mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + "/subscription:change-plan")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":\"" + planId + "\"}"))
                .andExpect(status().isOk());
        return planId;
    }

    private MvcResult reserve(String bearer, long amount, String reference) throws Exception {
        return mvc.perform(post("/api/v1/platform/usage/reservations")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"metric\":\"EMAILS_PER_CYCLE\",\"amount\":" + amount + ",\"reference\":\""
                                + reference + "\"}"))
                .andReturn();
    }

    private static String service(UUID tenant) {
        return TestJwt.service(tenant).perms("usage.reserve").bearer();
    }

    private JsonNode metric(String bearer, String name) throws Exception {
        JsonNode all = body(mvc.perform(get("/api/v1/platform/usage").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andReturn());
        for (JsonNode m : all) {
            if (name.equals(m.get("metric").asText())) {
                return m;
            }
        }
        throw new AssertionError("no metric " + name);
    }

    @Test
    void entitlementsAreAnnouncedAtSignupPlanChangeAndPlanEdit() throws Exception {
        UUID tenant = provisioned("Entitled Co");
        List<String> events = outbox(tenant, PlatformEvents.ENTITLEMENTS_CHANGED);
        assertThat(events).hasSize(1);
        JsonNode first = json.readTree(events.get(0));
        assertThat(first.get("planCode").asText()).isEqualTo("TRIAL");
        assertThat(first.get("status").asText()).isEqualTo("TRIALING");

        String planJson = plan(1000, "HARD");
        UUID planId = onPlan(tenant, planJson);
        events = outbox(tenant, PlatformEvents.ENTITLEMENTS_CHANGED);
        assertThat(events).hasSize(2);
        JsonNode changed = json.readTree(events.get(1));
        assertThat(changed.get("limits").get("EMAILS_PER_CYCLE").get("limit").asLong())
                .isEqualTo(1000);
        assertThat(changed.get("limits").get("USERS").get("enforcement").asText())
                .isEqualTo("HARD");
        assertThat(changed.get("features").toString()).isEqualTo("[\"automation\"]");

        // An operator edits the plan: every company on it hears about the new limit.
        mvc.perform(put("/api/v1/platform/admin/plans/" + planId)
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(planJson.replace("1000", "2000")))
                .andExpect(status().isOk());
        events = outbox(tenant, PlatformEvents.ENTITLEMENTS_CHANGED);
        assertThat(events).hasSize(3);
        assertThat(json.readTree(events.get(2))
                        .get("limits")
                        .get("EMAILS_PER_CYCLE")
                        .get("limit")
                        .asLong())
                .isEqualTo(2000);
    }

    @Test
    void reservationsStopAtTheHardLimitAndReleaseReturnsQuota() throws Exception {
        UUID tenant = provisioned("Sender Co");
        onPlan(tenant, plan(100, "HARD"));
        String svc = service(tenant);

        assertThat(reserve(svc, 60, "campaign-1").getResponse().getStatus()).isEqualTo(200);
        // A retried call returns the same reservation instead of holding twice.
        MvcResult again = reserve(svc, 60, "campaign-1");
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(again).get("status").asText()).isEqualTo("RESERVED");

        // Exactly at the limit is fine; one more is not.
        assertThat(reserve(svc, 40, "campaign-2").getResponse().getStatus()).isEqualTo(200);
        MvcResult over = reserve(svc, 1, "campaign-3");
        assertThat(over.getResponse().getStatus()).isEqualTo(422);
        assertThat(over.getResponse().getContentAsString())
                .contains("QUOTA_EXCEEDED")
                .contains("0 left");

        // Campaign 1 sent only 50 of 60; campaign 2 was cancelled.
        mvc.perform(post("/api/v1/platform/usage/reservations/campaign-1:confirm")
                        .header("Authorization", svc)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"used\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"));
        mvc.perform(post("/api/v1/platform/usage/reservations/campaign-2:release")
                        .header("Authorization", svc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RELEASED"));

        String owner = TestJwt.tenantUser(tenant).perms("usage.view").bearer();
        JsonNode emails = metric(owner, "EMAILS_PER_CYCLE");
        assertThat(emails.get("used").asLong()).isEqualTo(50);
        assertThat(emails.get("reserved").asLong()).isZero();
        assertThat(emails.get("available").asLong()).isEqualTo(50);
        assertThat(emails.get("perCycle").asBoolean()).isTrue();

        assertThat(reserve(svc, 50, "campaign-4").getResponse().getStatus()).isEqualTo(200);
        assertThat(reserve(svc, 1, "campaign-5").getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void concurrentReservationsNeverPassTheLimit() throws Exception {
        UUID tenant = provisioned("Busy Co");
        onPlan(tenant, plan(100, "HARD"));
        String svc = service(tenant);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                String ref = "batch-" + i;
                calls.add(() -> reserve(svc, 20, ref).getResponse().getStatus());
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : pool.invokeAll(calls)) {
                statuses.add(f.get());
            }
            assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(5);
            assertThat(statuses.stream().filter(s -> s == 422).count()).isEqualTo(7);
        } finally {
            pool.shutdown();
        }
        long held = jdbc.sql(
                        "SELECT COALESCE(SUM(amount), 0) FROM usage_reservation WHERE tenant_id = ? AND status = 'RESERVED'")
                .param(UuidBytes.toBytes(tenant))
                .query(Long.class)
                .single();
        assertThat(held).isEqualTo(100);
    }

    @Test
    void softLimitsWarnButAllow() throws Exception {
        UUID tenant = provisioned("Soft Co");
        onPlan(tenant, plan(10, "SOFT"));
        MvcResult r = reserve(service(tenant), 15, "soft-1");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(r).get("overSoftLimit").asBoolean()).isTrue();
    }

    @Test
    void onlyServicesReserveAndCompaniesStayApart() throws Exception {
        UUID tenant = provisioned("Careful Co");
        onPlan(tenant, plan(100, "HARD"));
        // A person, even with the permission, cannot hold quota.
        String person =
                TestJwt.tenantUser(tenant).perms("usage.reserve", "usage.view").bearer();
        assertThat(reserve(person, 5, "x-1").getResponse().getStatus()).isEqualTo(403);
        assertThat(reserve(TestJwt.service(tenant).bearer(), 5, "x-2")
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);

        assertThat(reserve(service(tenant), 30, "shared-ref").getResponse().getStatus())
                .isEqualTo(200);
        UUID other = provisioned("Other Co");
        onPlan(other, plan(100, "HARD"));
        // Same reference in another company is a different reservation and cannot be confirmed across.
        mvc.perform(post("/api/v1/platform/usage/reservations/shared-ref:confirm")
                        .header("Authorization", service(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"used\":1}"))
                .andExpect(status().isNotFound());
        String otherOwner = TestJwt.tenantUser(other).perms("usage.view").bearer();
        assertThat(metric(otherOwner, "EMAILS_PER_CYCLE").get("reserved").asLong())
                .isZero();

        // Operators see one company's usage from the console.
        mvc.perform(get("/api/v1/platform/admin/tenants/" + tenant + "/usage").header("Authorization", OPERATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.metric == 'EMAILS_PER_CYCLE')].reserved")
                        .value(30));
        mvc.perform(get("/api/v1/platform/admin/tenants/" + tenant + "/usage")
                        .header(
                                "Authorization",
                                TestJwt.tenantUser(tenant).perms("usage.view").bearer()))
                .andExpect(status().isForbidden());
    }

    @Test
    void identityReportsTheNumberOfPeople() throws Exception {
        UUID tenant = provisioned("Counted Co");
        assertThat(dispatcher.dispatch(new EventEnvelope(
                        UuidV7.next(),
                        PlatformEvents.USAGE_REPORTED,
                        1,
                        Instant.now(),
                        "Tenant",
                        tenant,
                        tenant,
                        null,
                        null,
                        "trace-usage",
                        json.valueToTree(Map.of("metric", "USERS", "value", 4)))))
                .isEqualTo(1);
        String owner = TestJwt.tenantUser(tenant).perms("usage.view").bearer();
        assertThat(metric(owner, "USERS").get("used").asLong()).isEqualTo(4);
        assertThat(metric(owner, "WORKSPACES").get("used").asLong()).isEqualTo(1);
    }

    @Test
    void companiesWhosePlanWasNeverAnnouncedAreAnnouncedOnce() throws Exception {
        UUID tenant = provisioned("Before Announcements Co");
        // As if the company was created before plans were announced.
        jdbc.sql("DELETE FROM outbox_event WHERE tenant_id = ? AND event_type = ?")
                .params(UuidBytes.toBytes(tenant), PlatformEvents.ENTITLEMENTS_CHANGED)
                .update();
        assertThat(entitlements.publishUnannounced()).isGreaterThanOrEqualTo(1);
        List<String> events = outbox(tenant, PlatformEvents.ENTITLEMENTS_CHANGED);
        assertThat(events).hasSize(1);
        JsonNode announced = json.readTree(events.get(0));
        assertThat(announced.get("planCode").asText()).isEqualTo("TRIAL");
        assertThat(announced.at("/limits/USERS/limit").asLong()).isEqualTo(3);

        entitlements.publishUnannounced();
        assertThat(outbox(tenant, PlatformEvents.ENTITLEMENTS_CHANGED))
                .as("announced once")
                .hasSize(1);
    }
}
