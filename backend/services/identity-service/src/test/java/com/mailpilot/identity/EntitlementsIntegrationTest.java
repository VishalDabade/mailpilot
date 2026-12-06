package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.mailpilot.identity.access.application.PermissionCatalog;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Module 5.6 in identity: the users limit, user counts for platform-service. */
@MailPilotIntegrationTest
class EntitlementsIntegrationTest {

    private static final String PASSWORD = "Harbour#Lights42";
    private static final AtomicInteger ADDRESS = new AtomicInteger(10);

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    UserAccountRepository accounts;

    @Autowired
    PasswordEncoder passwords;

    @Autowired
    EventDispatcher dispatcher;

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@acme.test";
    }

    /** A fresh company with one real Owner. */
    private record Company(UUID tenant, UserAccount owner) {}

    private Company company() {
        UUID tenant = UuidV7.next();
        UserAccount owner = provisioning
                .createTenantUser(tenant, email("owner"), "Olivia Owner", PASSWORD, SystemRoles.TENANT_OWNER, null)
                .orElseThrow();
        return new Company(tenant, owner);
    }

    private static String admin(UUID tenant, String... roles) {
        return TestJwt.tenantUser(tenant)
                .roles(roles.length == 0 ? new String[] {SystemRoles.TENANT_OWNER} : roles)
                .perms(PermissionCatalog.TENANT.toArray(String[]::new)) // an Owner/Admin holds every tenant permission
                .bearer();
    }

    private static MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request) {
        String address = "10.1.0." + ADDRESS.incrementAndGet();
        return request.with(csrf()).with(r -> {
            r.setRemoteAddr(address);
            return r;
        });
    }

    private UUID roleId(UUID tenant, String code) throws Exception {
        JsonNode roles = json.readTree(mvc.perform(get("/api/v1/identity/roles").header("Authorization", admin(tenant)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .get("data");
        for (JsonNode r : roles) {
            if (code.equals(r.get("code").asText())) {
                return UUID.fromString(r.get("id").asText());
            }
        }
        throw new AssertionError("no role " + code);
    }

    private String latestLink(String type, UUID userId, String field) throws Exception {
        List<String> rows = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE event_type = ? AND aggregate_id = ? ORDER BY occurred_at DESC")
                .params(type, UuidBytes.toBytes(userId))
                .query(String.class)
                .list();
        assertThat(rows).as(type + " published").isNotEmpty();
        String url = json.readTree(rows.get(0)).get(field).asText();
        return url.substring(url.indexOf("token=") + 6);
    }

    private UUID invite(UUID tenant, String email, UUID roleId) throws Exception {
        String body = json.writeValueAsString(
                Map.of("email", email, "name", "Ivan Invitee", "roles", List.of(Map.of("roleId", roleId.toString()))));
        String response = mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("INVITED"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(json.readTree(response).at("/data/id").asText());
    }

    private void entitled(UUID tenant, int users, String enforcement) {
        assertThat(dispatcher.dispatch(new EventEnvelope(
                        UuidV7.next(),
                        "EntitlementsChanged",
                        1,
                        Instant.now(),
                        "Tenant",
                        tenant,
                        tenant,
                        null,
                        null,
                        null,
                        json.valueToTree(Map.of(
                                "tenantId", tenant.toString(),
                                "planCode", "STARTER_M",
                                "status", "ACTIVE",
                                "currentPeriodEnd",
                                        Instant.now().plusSeconds(86_400).toString(),
                                "limits", Map.of("USERS", Map.of("limit", users, "enforcement", enforcement)),
                                "features", List.of("forms"))))))
                .isEqualTo(1);
    }

    private List<Long> reportedUsers(UUID tenant) throws Exception {
        List<Long> values = new java.util.ArrayList<>();
        for (String p : jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = 'UsageReported' ORDER BY occurred_at")
                .param(UuidBytes.toBytes(tenant))
                .query(String.class)
                .list()) {
            JsonNode n = json.readTree(p);
            assertThat(n.get("metric").asText()).isEqualTo("USERS");
            values.add(n.get("value").asLong());
        }
        return values;
    }

    private int tryInvite(UUID tenant, UUID roleId) throws Exception {
        String body = json.writeValueAsString(Map.of(
                "email",
                email("extra"),
                "name",
                "Extra Person",
                "roles",
                List.of(Map.of("roleId", roleId.toString()))));
        return mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    @Test
    void theUsersLimitStopsInvitesAndReactivationsAndCountsAreReported() throws Exception {
        Company c = company();
        entitled(c.tenant(), 2, "HARD");
        UUID viewer = roleId(c.tenant(), SystemRoles.VIEWER);

        UUID second = invite(c.tenant(), email("second"), viewer); // owner + 1 = the limit
        String over = mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email",
                                email("third"),
                                "name",
                                "Third",
                                "roles",
                                List.of(Map.of("roleId", viewer.toString()))))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("QUOTA_EXCEEDED"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(over).contains("Your plan allows 2 users.");

        // Deactivating someone frees a seat; reactivating them while the seat is taken is refused.
        mvc.perform(post("/api/v1/identity/users/" + second + ":deactivate").header("Authorization", admin(c.tenant())))
                .andExpect(status().isOk());
        assertThat(tryInvite(c.tenant(), viewer)).isEqualTo(201);
        mvc.perform(post("/api/v1/identity/users/" + second + ":activate").header("Authorization", admin(c.tenant())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("QUOTA_EXCEEDED"));

        assertThat(reportedUsers(c.tenant())).containsExactly(2L, 1L, 2L);
    }

    @Test
    void softLimitsAndCompaniesWithoutAPlanCopyAreNotBlocked() throws Exception {
        Company soft = company();
        entitled(soft.tenant(), 1, "SOFT");
        assertThat(tryInvite(soft.tenant(), roleId(soft.tenant(), SystemRoles.VIEWER)))
                .isEqualTo(201);

        Company unknown = company(); // EntitlementsChanged not received yet
        assertThat(tryInvite(unknown.tenant(), roleId(unknown.tenant(), SystemRoles.VIEWER)))
                .isEqualTo(201);
    }

    @Test
    void entitlementsOfOneCompanyNeverLimitAnother() throws Exception {
        Company tight = company();
        Company roomy = company();
        entitled(tight.tenant(), 1, "HARD");
        entitled(roomy.tenant(), 50, "HARD");
        assertThat(tryInvite(tight.tenant(), roleId(tight.tenant(), SystemRoles.VIEWER)))
                .isEqualTo(422);
        assertThat(tryInvite(roomy.tenant(), roleId(roomy.tenant(), SystemRoles.VIEWER)))
                .isEqualTo(201);
        assertThat(jdbc.sql("SELECT plan_code FROM tenant_entitlement WHERE tenant_id = ?")
                        .param(UuidBytes.toBytes(tight.tenant()))
                        .query(String.class)
                        .single())
                .isEqualTo("STARTER_M");
    }
}
