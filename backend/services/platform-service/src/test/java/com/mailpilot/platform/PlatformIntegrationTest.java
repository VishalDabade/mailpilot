package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Phase 1 platform-service checks on real MySQL: provisioning, organisation, workspaces, plan limits. */
@MailPilotIntegrationTest
class PlatformIntegrationTest {

    private static final UUID PLUS_PLAN = UUID.fromString("0193a000-0000-7000-8000-00000000f001");

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    JdbcClient jdbc;

    private EventEnvelope signup(UUID tenant, UUID owner, String company) {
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
        return new EventEnvelope(
                UuidV7.next(),
                PlatformEvents.TENANT_SIGNUP_REQUESTED,
                1,
                Instant.now(),
                "Tenant",
                tenant,
                tenant,
                null,
                owner,
                "trace-signup",
                json.valueToTree(payload));
    }

    private UUID provisioned(String company) {
        UUID tenant = UuidV7.next();
        assertThat(dispatcher.dispatch(signup(tenant, UUID.randomUUID(), company)))
                .isEqualTo(1);
        return tenant;
    }

    private static String owner(UUID tenant) {
        return TestJwt.tenantUser(tenant)
                .roles("TENANT_OWNER")
                .perms("org.view", "org.manage", "workspace.view", "workspace.manage", "billing.view")
                .bearer();
    }

    private List<String> outboxTypes(UUID tenant) {
        return jdbc.sql("SELECT event_type FROM outbox_event WHERE tenant_id = ? ORDER BY occurred_at")
                .param(UuidBytes.toBytes(tenant))
                .query(String.class)
                .list();
    }

    @Test
    void signupProvisionsTenantOnceAndAnnouncesIt() throws Exception {
        UUID tenant = UuidV7.next();
        UUID ownerId = UUID.randomUUID();
        EventEnvelope event = signup(tenant, ownerId, "Acme Retail Pvt Ltd");

        assertThat(dispatcher.dispatch(event)).isEqualTo(1);
        assertThat(dispatcher.dispatch(event)).as("same event is deduplicated").isZero();
        assertThat(dispatcher.dispatch(signup(tenant, ownerId, "Acme Retail Pvt Ltd")))
                .as("a second request for the same tenant runs but changes nothing")
                .isEqualTo(1);

        assertThat(outboxTypes(tenant))
                .as("one transaction: same time, no order")
                .containsExactlyInAnyOrder(
                        PlatformEvents.WORKSPACE_CHANGED,
                        PlatformEvents.TENANT_PROVISIONED,
                        PlatformEvents.ENTITLEMENTS_CHANGED);
        String provisioned = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = 'TenantProvisioned'")
                .param(UuidBytes.toBytes(tenant))
                .query(String.class)
                .single();
        assertThat(json.readTree(provisioned).get("ownerUserId").asText()).isEqualTo(ownerId.toString());
        assertThat(json.readTree(provisioned).get("code").asText()).matches("acme-retail-pvt-ltd-[a-z0-9]{6}");

        mvc.perform(get("/api/v1/platform/organization").header("Authorization", owner(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Acme Retail Pvt Ltd"))
                .andExpect(jsonPath("$.data.status").value("TRIAL"));
        mvc.perform(get("/api/v1/platform/workspaces").header("Authorization", owner(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].slug").value("main"))
                .andExpect(jsonPath("$.data[0].defaultWorkspace").value(true))
                .andExpect(jsonPath("$.data[0].timeZone").value("Asia/Kolkata"));
        mvc.perform(get("/api/v1/platform/subscription").header("Authorization", owner(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("TRIAL"))
                .andExpect(jsonPath("$.data.status").value("TRIALING"))
                .andExpect(jsonPath("$.data.limits[*].metric", hasItem("WORKSPACES")));
    }

    @Test
    void organisationUpdateNeedsPermissionValidatesAndIsAudited() throws Exception {
        UUID tenant = provisioned("Blue Bakery");
        String viewer = TestJwt.tenantUser(tenant).perms("org.view").bearer();

        mvc.perform(patch("/api/v1/platform/organization")
                        .header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Nope\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("PERMISSION_DENIED"));
        mvc.perform(patch("/api/v1/platform/organization")
                        .header("Authorization", owner(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"\",\"website\":\"not a url\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        mvc.perform(patch("/api/v1/platform/organization")
                        .header("Authorization", owner(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Blue Bakery & Co\",\"website\":\"https://bluebakery.example\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Blue Bakery & Co"))
                .andExpect(jsonPath("$.data.website").value("https://bluebakery.example"));
        assertThat(outboxTypes(tenant)).contains("AuditableActionPerformed");
    }

    @Test
    void workspacesFollowPlanLimitsAndTheDefaultCannotBeDeleted() throws Exception {
        UUID tenant = provisioned("Green Farms");
        String bearer = owner(tenant);
        String body = "{\"name\":\"Mumbai Store\",\"timeZone\":\"Asia/Kolkata\",\"locale\":\"en\"}";

        mvc.perform(post("/api/v1/platform/workspaces")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("QUOTA_EXCEEDED"));

        // Move this tenant to a plan with room for three workspaces.
        jdbc.sql(
                        "INSERT IGNORE INTO plan (id, code, name, tier, status, price, currency, public, created_at, version) "
                                + "VALUES (?, 'TEST_PLUS', 'Test plus', 'GROWTH', 'ACTIVE', 0, 'INR', FALSE, UTC_TIMESTAMP(6), 0)")
                .param(UuidBytes.toBytes(PLUS_PLAN))
                .update();
        jdbc.sql(
                        "INSERT IGNORE INTO plan_limit (plan_id, metric, limit_value, enforcement) VALUES (?, 'WORKSPACES', 3, 'HARD')")
                .param(UuidBytes.toBytes(PLUS_PLAN))
                .update();
        jdbc.sql("UPDATE subscription SET plan_id = ? WHERE tenant_id = ?")
                .params(UuidBytes.toBytes(PLUS_PLAN), UuidBytes.toBytes(tenant))
                .update();

        String created = mvc.perform(post("/api/v1/platform/workspaces")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.slug").value("mumbai-store"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String id = json.readTree(created).at("/data/id").asText();
        mvc.perform(post("/api/v1/platform/workspaces")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.slug").value("mumbai-store-2"));
        mvc.perform(post("/api/v1/platform/workspaces")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X\",\"timeZone\":\"Mars/Base\",\"locale\":\"en\"}"))
                .andExpect(status().isBadRequest());

        String defaultId = json.readTree(
                        mvc.perform(get("/api/v1/platform/workspaces").header("Authorization", bearer))
                                .andExpect(jsonPath("$.data", hasSize(3)))
                                .andReturn()
                                .getResponse()
                                .getContentAsString())
                .at("/data/0/id")
                .asText();
        mvc.perform(delete("/api/v1/platform/workspaces/" + defaultId).header("Authorization", bearer))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INVALID_STATE_TRANSITION"));

        // Another company cannot see or change this workspace.
        UUID other = provisioned("Red Rocket");
        mvc.perform(patch("/api/v1/platform/workspaces/" + id)
                        .header("Authorization", owner(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound());

        mvc.perform(delete("/api/v1/platform/workspaces/" + id).header("Authorization", bearer))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/platform/workspaces").header("Authorization", bearer))
                .andExpect(jsonPath("$.data", hasSize(2)));
        assertThat(outboxTypes(tenant).stream().filter(PlatformEvents.WORKSPACE_CHANGED::equals))
                .hasSize(4);
    }

    @Test
    void plansAreVisibleToAnySignedInUser() throws Exception {
        mvc.perform(get("/api/v1/platform/plans")
                        .header(
                                "Authorization",
                                TestJwt.tenantUser(UuidV7.next()).bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("TRIAL")));
        mvc.perform(get("/api/v1/platform/plans")).andExpect(status().isUnauthorized());
    }
}
