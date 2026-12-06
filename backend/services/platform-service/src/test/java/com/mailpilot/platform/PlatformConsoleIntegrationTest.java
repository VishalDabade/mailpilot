package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Platform console (modules 1.2, 1.3, 1.5) on real MySQL. */
@MailPilotIntegrationTest
class PlatformConsoleIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    JdbcClient jdbc;

    private static final String OPERATOR = TestJwt.platformUser()
            .roles("PLATFORM_OPERATOR")
            .perms("platform.tenant.view", "platform.tenant.manage", "platform.plan.manage")
            .bearer();
    private static final String FINANCE = TestJwt.platformUser()
            .roles("PLATFORM_FINANCE")
            .perms("platform.tenant.view", "platform.finance.view")
            .bearer();
    private static final String SUPER_ADMIN = TestJwt.platformUser()
            .roles("PLATFORM_SUPER_ADMIN")
            .perms("platform.tenant.view", "platform.tenant.manage", "platform.plan.manage", "platform.config.manage")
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

    private String paidPlan(String code) throws Exception {
        return """
                {"code":"%s","name":"Growth %s","description":"For growing teams","tier":"GROWTH",
                 "billingInterval":"MONTHLY","price":2999.00,"currency":"INR","publicPlan":true,
                 "limits":[{"metric":"CONTACTS","value":25000,"enforcement":"HARD"},
                           {"metric":"WORKSPACES","value":3,"enforcement":"HARD"}],
                 "features":{"automation":true,"ab_testing":true,"dedicated_ip":false}}"""
                .formatted(code, code);
    }

    private static String code() {
        return "G"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    @Test
    void tenantUsersCannotReachTheConsole() throws Exception {
        UUID tenant = provisioned("Curious Co");
        String owner = TestJwt.tenantUser(tenant)
                .roles("TENANT_OWNER")
                .perms("platform.tenant.view", "platform.tenant.manage", "org.view")
                .bearer();
        mvc.perform(get("/api/v1/platform/admin/tenants").header("Authorization", owner))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + ":suspend")
                        .header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/platform/admin/tenants")).andExpect(status().isUnauthorized());
    }

    @Test
    void operatorsFindCompaniesAndSeeTheirDetail() throws Exception {
        String name = "Findable " + UUID.randomUUID().toString().substring(0, 8);
        UUID tenant = provisioned(name);

        mvc.perform(get("/api/v1/platform/admin/tenants")
                        .param("search", name.toLowerCase(Locale.ROOT))
                        .header("Authorization", FINANCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(tenant.toString()))
                .andExpect(jsonPath("$.data[0].status").value("TRIAL"))
                .andExpect(jsonPath("$.data[0].planName").value("Free trial"))
                .andExpect(jsonPath("$.data[0].subscriptionStatus").value("TRIALING"))
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        mvc.perform(get("/api/v1/platform/admin/tenants/" + tenant).header("Authorization", FINANCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.workspaces").value(1))
                .andExpect(jsonPath("$.data.subscription.planCode").value("TRIAL"));

        mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + ":suspend")
                        .header("Authorization", FINANCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/platform/admin/tenants/" + UuidV7.next()).header("Authorization", FINANCE))
                .andExpect(status().isNotFound());
    }

    @Test
    void suspendReactivateAndCloseAreAnnouncedToIdentity() throws Exception {
        UUID tenant = provisioned("Lifecycle Ltd");
        String path = "/api/v1/platform/admin/tenants/" + tenant;

        mvc.perform(post(path + ":suspend")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path + ":reactivate").header("Authorization", OPERATOR))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post(path + ":suspend")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Spam complaints over threshold\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.data.statusReason").value("Spam complaints over threshold"));

        mvc.perform(post(path + ":reactivate").header("Authorization", OPERATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("TRIAL"))
                .andExpect(jsonPath("$.data.statusReason").doesNotExist());

        mvc.perform(post(path + ":close")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Customer asked to leave\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
        mvc.perform(post(path + ":suspend")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"late\"}"))
                .andExpect(status().isUnprocessableEntity());

        List<String> changes = outbox(tenant, PlatformEvents.TENANT_STATUS_CHANGED);
        assertThat(changes).hasSize(3);
        assertThat(changes.stream().map(this::statusOf).toList()).containsExactly("SUSPENDED", "TRIAL", "CLOSED");
        assertThat(json.readTree(changes.getFirst()).get("code").asText()).startsWith("lifecycle-ltd-");
        List<String> audits = outbox(tenant, "AuditableActionPerformed");
        assertThat(audits).hasSizeGreaterThanOrEqualTo(3);
        // audit-service stores who acted as they were named at the time.
        assertThat(audits).allSatisfy(p -> {
            JsonNode audit = json.readTree(p);
            assertThat(audit.get("actorType").asText()).isEqualTo("PLATFORM");
            assertThat(audit.get("actorName").asText()).isEqualTo("Test User");
        });
    }

    private String statusOf(String payload) {
        try {
            return json.readTree(payload).get("status").asText();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void plansAreCreatedEditedArchivedAndUsedForPlanChanges() throws Exception {
        String code = code();
        JsonNode created = body(mvc.perform(post("/api/v1/platform/admin/plans")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paidPlan(code)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.features.automation").value(true))
                .andExpect(jsonPath("$.data.limits[*].metric", hasItem("CONTACTS")))
                .andReturn());
        String planId = created.get("id").asText();

        mvc.perform(post("/api/v1/platform/admin/plans")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paidPlan(code)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/platform/admin/plans")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paidPlan(code()).replace("\"automation\"", "\"teleport\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/platform/admin/plans")
                        .header("Authorization", FINANCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paidPlan(code())))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/v1/platform/admin/plans/" + planId)
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paidPlan(code).replace("2999.00", "3499.00").replace("YEAR", "YEAR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.price").value(3499.00))
                .andExpect(jsonPath("$.data.code").value(code));

        // Move a trial company to the new plan: it starts paying, a new monthly period starts.
        UUID tenant = provisioned("Upgrader Inc");
        mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + "/subscription:change-plan")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":\"" + planId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.trialEndsAt").doesNotExist())
                .andExpect(jsonPath("$.data.subscription.planCode").value(code))
                .andExpect(jsonPath("$.data.subscription.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.history[0].event").value("PLAN_CHANGED"))
                .andExpect(jsonPath("$.data.history[0].fromPlan").value("Free trial"));
        assertThat(outbox(tenant, PlatformEvents.SUBSCRIPTION_CHANGED)).hasSize(1);

        mvc.perform(get("/api/v1/platform/subscription")
                        .header(
                                "Authorization",
                                TestJwt.tenantUser(tenant).perms("billing.view").bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value(code));

        // Not on a trial any more.
        mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + "/subscription:extend-trial")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":7}"))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/api/v1/platform/admin/plans/" + planId + ":archive").header("Authorization", OPERATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.subscriptions").value(1));
        UUID other = provisioned("Late Adopter");
        mvc.perform(post("/api/v1/platform/admin/tenants/" + other + "/subscription:change-plan")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":\"" + planId + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/platform/plans")
                        .header("Authorization", TestJwt.tenantUser(other).bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", org.hamcrest.Matchers.not(hasItem(code))));
    }

    @Test
    void trialsCanBeExtended() throws Exception {
        UUID tenant = provisioned("Needs Time");
        JsonNode before =
                body(mvc.perform(get("/api/v1/platform/admin/tenants/" + tenant).header("Authorization", OPERATOR))
                        .andReturn());
        Instant end =
                Instant.parse(before.get("subscription").get("currentPeriodEnd").asText());

        JsonNode after =
                body(mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + "/subscription:extend-trial")
                                .header("Authorization", OPERATOR)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"days\":10}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.history[0].event").value("TRIAL_EXTENDED"))
                        .andReturn());
        Instant extended =
                Instant.parse(after.get("subscription").get("currentPeriodEnd").asText());
        assertThat(ChronoUnit.DAYS.between(end, extended)).isEqualTo(10);
        assertThat(Instant.parse(after.get("trialEndsAt").asText())).isEqualTo(extended);

        mvc.perform(post("/api/v1/platform/admin/tenants/" + tenant + "/subscription:extend-trial")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":500}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theTrialPlanCannotBeArchived() throws Exception {
        String trialId = jdbc.sql("SELECT BIN_TO_UUID(id) FROM plan WHERE code = 'TRIAL'")
                .query(String.class)
                .single();
        mvc.perform(post("/api/v1/platform/admin/plans/" + trialId + ":archive").header("Authorization", OPERATOR))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/platform/admin/plans/catalogue").header("Authorization", FINANCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.metrics", hasItem("CONTACTS")))
                .andExpect(jsonPath("$.data.features.automation").exists());
    }

    @Test
    void globalSettingsNeedConfigPermissionAndAVersion() throws Exception {
        JsonNode current =
                body(mvc.perform(get("/api/v1/platform/admin/settings").header("Authorization", OPERATOR))
                        .andExpect(status().isOk())
                        .andReturn());
        long version = current.get("version").asLong();
        String update =
                """
                {"platformName":"MailPilot","supportEmail":"support@mailpilot.example","defaultCurrency":"inr",
                 "defaultTimeZone":"Asia/Kolkata","defaultLocale":"en-IN","version":%d}""";

        mvc.perform(put("/api/v1/platform/admin/settings")
                        .header("Authorization", OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(version)))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/platform/admin/settings")
                        .header("Authorization", SUPER_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(version).replace("Asia/Kolkata", "Mars/Olympus")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/platform/admin/settings")
                        .header("Authorization", SUPER_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultCurrency").value("INR"))
                .andExpect(jsonPath("$.data.defaultLocale").value("en-IN"))
                .andExpect(jsonPath("$.data.version").value(version + 1));
        mvc.perform(put("/api/v1/platform/admin/settings")
                        .header("Authorization", SUPER_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(version)))
                .andExpect(status().isConflict());
    }
}
