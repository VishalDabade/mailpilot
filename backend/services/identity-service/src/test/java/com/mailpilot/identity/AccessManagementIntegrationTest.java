package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.PermissionCatalog;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Module 4 access management and password reset on real MySQL. */
@MailPilotIntegrationTest
class AccessManagementIntegrationTest {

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

    @Test
    void invitedPersonAcceptsChoosesAPasswordAndIsSignedIn() throws Exception {
        Company c = company();
        String email = email("invitee");
        UUID invitee = invite(c.tenant(), email, roleId(c.tenant(), SystemRoles.VIEWER));
        String token = latestLink("UserInvited", invitee, "acceptUrl");

        mvc.perform(get("/invite").param("token", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("Join your team on MailPilot")));

        String weak = mvc.perform(from(post("/invite"))
                        .param("token", token)
                        .param("name", "Ivan Invitee")
                        .param("password", "short1"))
                .andExpect(status().isBadRequest())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(weak).contains("Use at least 10 characters.").doesNotContain("short1");

        MockHttpSession session = new MockHttpSession();
        mvc.perform(from(post("/invite"))
                        .session(session)
                        .param("token", token)
                        .param("name", "Ivan I.")
                        .param("password", PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost:5174/?welcome"));
        assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT"))
                .as("signed in")
                .isNotNull();

        UserAccount joined = accounts.findById(invitee).orElseThrow();
        assertThat(joined.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(joined.getName()).isEqualTo("Ivan I.");
        assertThat(passwords.matches(PASSWORD, joined.getPasswordHash())).isTrue();

        mvc.perform(get("/invite").param("token", token))
                .andExpect(content().string(containsString("This invitation was already used")));
        mvc.perform(get("/api/v1/identity/users")
                        .param("search", "invitee-")
                        .header("Authorization", admin(c.tenant())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].email").value(email))
                .andExpect(jsonPath("$.data[0].roles[0].roleCode").value(SystemRoles.VIEWER));
    }

    @Test
    void anExistingEmailCannotBeInvitedAndARevokedInvitationStopsWorking() throws Exception {
        Company c = company();
        UUID viewer = roleId(c.tenant(), SystemRoles.VIEWER);
        mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email", c.owner().getEmail(),
                                "name", "Dup",
                                "roles", List.of(Map.of("roleId", viewer.toString()))))))
                .andExpect(status().isConflict());

        UUID invitee = invite(c.tenant(), email("revoked"), viewer);
        String first = latestLink("UserInvited", invitee, "acceptUrl");
        mvc.perform(post("/api/v1/identity/invitations/" + invitee + ":resend")
                        .header("Authorization", admin(c.tenant())))
                .andExpect(status().isOk());
        String second = latestLink("UserInvited", invitee, "acceptUrl");
        assertThat(second).isNotEqualTo(first);
        mvc.perform(get("/invite").param("token", first))
                .andExpect(content().string(containsString("This invitation link doesn't work")));

        mvc.perform(post("/api/v1/identity/invitations/" + invitee + ":revoke")
                        .header("Authorization", admin(c.tenant())))
                .andExpect(status().isNoContent());
        mvc.perform(get("/invite").param("token", second))
                .andExpect(content().string(containsString("This invitation link doesn't work")));
        mvc.perform(get("/api/v1/identity/users/" + invitee).header("Authorization", admin(c.tenant())))
                .andExpect(status().isNotFound());
    }

    @Test
    void peopleOfAnotherCompanyAreInvisible() throws Exception {
        Company c = company();
        Company other = company();
        mvc.perform(get("/api/v1/identity/users/" + c.owner().getId()).header("Authorization", admin(other.tenant())))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/identity/users/" + c.owner().getId() + ":deactivate")
                        .header("Authorization", admin(other.tenant())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/identity/users").header("Authorization", admin(other.tenant())))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(other.owner().getId().toString()));
    }

    @Test
    void theLastOwnerCannotBeRemovedOrDeactivated() throws Exception {
        Company c = company();
        UUID viewer = roleId(c.tenant(), SystemRoles.VIEWER);
        mvc.perform(put("/api/v1/identity/users/" + c.owner().getId() + "/role-assignments")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(List.of(Map.of("roleId", viewer.toString())))))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.error.message").value(containsString("Owner")));
        mvc.perform(post("/api/v1/identity/users/" + c.owner().getId() + ":deactivate")
                        .header("Authorization", admin(c.tenant())))
                .andExpect(status().is4xxClientError());
        assertThat(accounts.findById(c.owner().getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.ACTIVE);

        // An Admin (not an Owner) may not touch the Owner role at all.
        mvc.perform(post("/api/v1/identity/users/" + c.owner().getId() + ":deactivate")
                        .header("Authorization", admin(c.tenant(), SystemRoles.TENANT_ADMIN)))
                .andExpect(status().isForbidden());
    }

    @Test
    void customRolesCannotGrantMoreThanTheCallerHas() throws Exception {
        Company c = company();
        String limited = TestJwt.tenantUser(c.tenant())
                .roles(SystemRoles.TENANT_ADMIN)
                .perms("role.view", "role.manage", "contact.view")
                .bearer();
        mvc.perform(post("/api/v1/identity/roles")
                        .header("Authorization", limited)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name",
                                "Too strong",
                                "grants",
                                List.of(Map.of("permission", "user.manage", "scope", "ALL"))))))
                .andExpect(status().isForbidden());

        String created = mvc.perform(post("/api/v1/identity/roles")
                        .header("Authorization", limited)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name",
                                "Contact reader",
                                "grants",
                                List.of(Map.of("permission", "contact.view", "scope", "OWN"))))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.system").value(false))
                .andExpect(jsonPath("$.data.grants[0].scope").value("OWN"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String id = json.readTree(created).at("/data/id").asText();

        mvc.perform(patch("/api/v1/identity/roles/" + roleId(c.tenant(), SystemRoles.VIEWER))
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name",
                                "Viewer+",
                                "grants",
                                List.of(Map.of("permission", "user.view", "scope", "ALL"))))))
                .andExpect(status().is4xxClientError());

        mvc.perform(get("/api/v1/identity/roles").header("Authorization", admin(UuidV7.next())))
                .andExpect(jsonPath("$.data[?(@.id == '" + id + "')]").isEmpty());
        mvc.perform(delete("/api/v1/identity/roles/" + id).header("Authorization", limited))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/identity/permissions").header("Authorization", limited))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].label").isNotEmpty());
    }

    @Test
    void teamsHaveUniqueNamesAndMembersFromTheCompany() throws Exception {
        Company c = company();
        Company other = company();
        String created = mvc.perform(post("/api/v1/identity/teams")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Growth", "description", "Lifecycle team"))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String id = json.readTree(created).at("/data/id").asText();

        mvc.perform(post("/api/v1/identity/teams")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "growth"))))
                .andExpect(status().isConflict());

        mvc.perform(put("/api/v1/identity/teams/" + id + "/members")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                List.of(Map.of("userId", other.owner().getId().toString())))))
                .andExpect(status().isBadRequest());

        mvc.perform(put("/api/v1/identity/teams/" + id + "/members")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                List.of(Map.of("userId", c.owner().getId().toString(), "roleInTeam", "LEAD")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.members[0].roleInTeam").value("LEAD"));

        mvc.perform(get("/api/v1/identity/teams").header("Authorization", admin(other.tenant())))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete("/api/v1/identity/teams/" + id).header("Authorization", admin(c.tenant())))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/identity/teams")
                        .header("Authorization", admin(c.tenant()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Growth"))))
                .andExpect(status().isCreated());
    }

    @Test
    void forgottenPasswordIsResetOnceWithoutRevealingWhichEmailsExist() throws Exception {
        Company c = company();
        String known = mvc.perform(
                        from(post("/forgot-password")).param("email", c.owner().getEmail()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String unknown = mvc.perform(from(post("/forgot-password")).param("email", email("nobody")))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(known).contains("Check your email");
        assertThat(unknown).contains("Check your email");

        String token = latestLink("PasswordResetRequested", c.owner().getId(), "resetUrl");
        mvc.perform(get("/reset-password").param("token", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("Choose a new password")));

        String newPassword = "Lantern#Coast77";
        mvc.perform(from(post("/reset-password")).param("token", token).param("password", "password123"))
                .andExpect(status().isBadRequest());
        mvc.perform(from(post("/reset-password")).param("token", token).param("password", newPassword))
                .andExpect(redirectedUrl("/login?reset"));
        assertThat(passwords.matches(
                        newPassword,
                        accounts.findById(c.owner().getId()).orElseThrow().getPasswordHash()))
                .isTrue();
        mvc.perform(get("/reset-password").param("token", token))
                .andExpect(content().string(containsString("This link was already used")));
        mvc.perform(get("/login").param("reset", ""))
                .andExpect(content().string(containsString("Your password was changed")))
                .andExpect(content().string(containsString("Forgot password?")));
    }
}
