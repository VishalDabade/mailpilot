package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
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
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.tenancy.application.TenantSignInPolicy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Platform console, identity side: platform users (1.4), company people and status (1.2). */
@MailPilotIntegrationTest
class PlatformAdminIntegrationTest {

    private static final String PASSWORD = "Harbour#Lights42";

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
    EventDispatcher dispatcher;

    @Autowired
    TenantSignInPolicy signInPolicy;

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@mailpilot.test";
    }

    private UserAccount superAdmin() {
        return provisioning
                .createPlatformUser(email("super"), "Sam Super", PASSWORD, SystemRoles.PLATFORM_SUPER_ADMIN)
                .orElseThrow();
    }

    private static String platformToken(UUID userId, String... perms) {
        return TestJwt.platformUser(userId)
                .roles(SystemRoles.PLATFORM_SUPER_ADMIN)
                .perms(perms)
                .bearer();
    }

    private JsonNode data(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString())
                .get("data");
    }

    private JsonNode invite(String token, String email, String role) throws Exception {
        return data(mvc.perform(post("/api/v1/identity/admin/platform-users")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "name", "Pat Platform", "role", role))))
                .andExpect(status().isCreated()));
    }

    @Test
    void superAdminsInvitePlatformStaffWhoJoinWithoutACompany() throws Exception {
        UserAccount me = superAdmin();
        String token = platformToken(me.getId(), "platform.user.manage");
        String email = email("operator");

        mvc.perform(get("/api/v1/identity/admin/platform-roles").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem(SystemRoles.PLATFORM_OPERATOR)))
                .andExpect(jsonPath("$.data.length()").value(3));

        JsonNode invited = invite(token, email, SystemRoles.PLATFORM_OPERATOR);
        UUID id = UUID.fromString(invited.get("id").asText());
        assertThat(invited.get("status").asText()).isEqualTo("INVITED");
        assertThat(invited.get("roles").get(0).asText()).isEqualTo(SystemRoles.PLATFORM_OPERATOR);
        assertThat(invited.get("invitedAt").isNull()).isFalse();

        // Tenant roles and duplicate addresses are refused.
        mvc.perform(post("/api/v1/identity/admin/platform-users")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", email("x"), "name", "X", "role", SystemRoles.TENANT_OWNER))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/identity/admin/platform-users")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", email, "name", "X", "role", SystemRoles.PLATFORM_FINANCE))))
                .andExpect(status().isConflict());

        String invitation = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE event_type = 'UserInvited' AND aggregate_id = ?")
                .param(UuidBytes.toBytes(id))
                .query(String.class)
                .single();
        String url = json.readTree(invitation).get("acceptUrl").asText();
        String inviteToken = url.substring(url.indexOf("token=") + 6);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM user_invitation WHERE tenant_id IS NULL AND user_id = ?")
                        .param(UuidBytes.toBytes(id))
                        .query(Long.class)
                        .single())
                .isEqualTo(1);

        mvc.perform(post("/invite")
                        .with(csrf())
                        .with(r -> {
                            r.setRemoteAddr("10.9.0.1");
                            return r;
                        })
                        .param("token", inviteToken)
                        .param("name", "Pat Platform")
                        .param("password", PASSWORD))
                .andExpect(status().is3xxRedirection());
        UserAccount joined = accounts.findById(id).orElseThrow();
        assertThat(joined.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(joined.getTenantId()).isNull();

        // Role change, then deactivate / activate.
        mvc.perform(put("/api/v1/identity/admin/platform-users/" + id + "/role")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"" + SystemRoles.PLATFORM_FINANCE + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0]").value(SystemRoles.PLATFORM_FINANCE))
                .andExpect(jsonPath("$.data.roles.length()").value(1));
        mvc.perform(post("/api/v1/identity/admin/platform-users/" + id + ":deactivate")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
        mvc.perform(post("/api/v1/identity/admin/platform-users/" + id + ":activate")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mvc.perform(get("/api/v1/identity/admin/platform-users")
                        .param("search", email)
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(id.toString()));
    }

    @Test
    void theLastSuperAdminStaysAndYouCannotDeactivateYourself() throws Exception {
        UserAccount me = superAdmin();
        String token = platformToken(me.getId(), "platform.user.manage");
        mvc.perform(post("/api/v1/identity/admin/platform-users/" + me.getId() + ":deactivate")
                        .header("Authorization", token))
                .andExpect(status().isUnprocessableEntity());

        // Only super admins in a fresh set: deactivate every other active one, then try to demote the last.
        List<UUID> others = jdbc.sql(
                        """
                SELECT a.user_id FROM role_assignment a JOIN role r ON r.id = a.role_id
                JOIN user_account u ON u.id = a.user_id
                WHERE a.tenant_id IS NULL AND r.code = 'PLATFORM_SUPER_ADMIN' AND u.status = 'ACTIVE' AND u.id <> ?""")
                .param(UuidBytes.toBytes(me.getId()))
                .query((rs, i) -> UuidBytes.fromBytes(rs.getBytes(1)))
                .list();
        jdbc.sql("UPDATE user_account SET status = 'DISABLED' WHERE id IN ("
                        + String.join(
                                ",",
                                others.stream()
                                        .map(u -> "UUID_TO_BIN('" + u + "')")
                                        .toList()) + ")")
                .update();
        try {
            UserAccount helper = superAdmin();
            String helperToken = platformToken(helper.getId(), "platform.user.manage");
            jdbc.sql("UPDATE user_account SET status = 'DISABLED' WHERE id = ?")
                    .param(UuidBytes.toBytes(helper.getId()))
                    .update();
            mvc.perform(put("/api/v1/identity/admin/platform-users/" + me.getId() + "/role")
                            .header("Authorization", helperToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"role\":\"" + SystemRoles.PLATFORM_OPERATOR + "\"}"))
                    .andExpect(status().isUnprocessableEntity());
        } finally {
            if (!others.isEmpty()) {
                jdbc.sql("UPDATE user_account SET status = 'ACTIVE' WHERE id IN ("
                                + String.join(
                                        ",",
                                        others.stream()
                                                .map(u -> "UUID_TO_BIN('" + u + "')")
                                                .toList()) + ")")
                        .update();
            }
        }
    }

    @Test
    void companyPeopleCannotUseTheConsoleAndOperatorsSeeCompanyPeople() throws Exception {
        UUID tenant = UuidV7.next();
        UserAccount owner = provisioning
                .createTenantUser(tenant, email("owner"), "Olive Owner", PASSWORD, SystemRoles.TENANT_OWNER, null)
                .orElseThrow();
        String tenantToken = TestJwt.tenantUser(tenant, owner.getId())
                .roles(SystemRoles.TENANT_OWNER)
                .perms("platform.user.manage", "platform.tenant.view", "user.view")
                .bearer();
        mvc.perform(get("/api/v1/identity/admin/platform-users").header("Authorization", tenantToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/identity/admin/tenants/" + tenant + "/users").header("Authorization", tenantToken))
                .andExpect(status().isForbidden());

        String finance = TestJwt.platformUser()
                .roles(SystemRoles.PLATFORM_FINANCE)
                .perms("platform.tenant.view")
                .bearer();
        mvc.perform(get("/api/v1/identity/admin/tenants/" + tenant + "/users").header("Authorization", finance))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].email").value(owner.getEmail()))
                .andExpect(jsonPath("$.data[0].roles[0]").exists());
        mvc.perform(get("/api/v1/identity/admin/tenants/" + tenant + "/sign-ins")
                        .header("Authorization", finance))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/identity/admin/platform-users").header("Authorization", finance))
                .andExpect(status().isForbidden());
    }

    @Test
    void tenantStatusChangesBlockAndAllowSignIn() {
        UUID tenant = UuidV7.next();
        assertThat(signInPolicy.allowsSignIn(tenant)).isTrue();
        dispatcher.dispatch(statusEvent(tenant, "SUSPENDED"));
        assertThat(signInPolicy.allowsSignIn(tenant)).isFalse();
        dispatcher.dispatch(statusEvent(tenant, "ACTIVE"));
        assertThat(signInPolicy.allowsSignIn(tenant)).isTrue();
        dispatcher.dispatch(statusEvent(tenant, "CLOSED"));
        assertThat(signInPolicy.allowsSignIn(tenant)).isFalse();
    }

    private EventEnvelope statusEvent(UUID tenant, String status) {
        return new EventEnvelope(
                UuidV7.next(),
                "TenantStatusChanged",
                1,
                Instant.now(),
                "Tenant",
                tenant,
                tenant,
                null,
                null,
                null,
                json.valueToTree(Map.of("tenantId", tenant.toString(), "code", "acme-x1", "status", status)));
    }
}
