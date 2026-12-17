package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.identity.account.domain.RoleTemplates;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The users, roles, sessions and sign-in history APIs, and the rules that keep the organization manageable. */
class AccountApiIntegrationTest extends IdentityIntegrationTest {

    private final UUID me = UUID.randomUUID();

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() ? null : json.readTree(body);
    }

    @Test
    void listingUsersNeedsThePermission() throws Exception {
        call(get("/api/v1/identity/users"), 401);
        JsonNode denied =
                call(get("/api/v1/identity/users").header("Authorization", bearer(me, "audience.contact.view")), 403);
        assertThat(denied.path("error").path("code").asText()).isEqualTo("PERMISSION_DENIED");
    }

    @Test
    void usersCanBeSearchedAndFilteredByStatus() throws Exception {
        String email = email("findme");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        String token = bearer(me, "access.user.view");

        JsonNode found = call(
                get("/api/v1/identity/users").param("q", email.substring(0, 14)).header("Authorization", token), 200);
        assertThat(found.path("data")).hasSize(1);
        assertThat(found.path("data").get(0).path("roles").get(0).path("code").asText())
                .isEqualTo("VIEWER");
        assertThat(found.path("meta").path("totalElements").asLong()).isEqualTo(1);

        JsonNode invited = call(
                get("/api/v1/identity/users")
                        .param("filter", "status:eq:INVITED")
                        .header("Authorization", token),
                200);
        invited.path("data").forEach(u -> assertThat(u.path("status").asText()).isEqualTo("INVITED"));

        JsonNode detail = call(get("/api/v1/identity/users/{id}", id).header("Authorization", token), 200);
        assertThat(detail.path("data").path("email").asText()).isEqualTo(email);
        assertThat(detail.path("data").path("version").asLong()).isZero();
        call(get("/api/v1/identity/users/{id}", UUID.randomUUID()).header("Authorization", token), 404);
    }

    @Test
    void renamingChecksTheVersion() throws Exception {
        UUID id = createUser(email("rename"), RoleTemplates.VIEWER);
        String token = bearer(me, "access.user.update");

        JsonNode renamed = call(
                put("/api/v1/identity/users/{id}", id)
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("version", 0, "name", "New Name"))),
                200);
        assertThat(renamed.path("data").path("name").asText()).isEqualTo("New Name");

        JsonNode stale = call(
                put("/api/v1/identity/users/{id}", id)
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("version", 0, "name", "Other"))),
                409);
        assertThat(stale.path("error").path("code").asText()).isEqualTo("VERSION_CONFLICT");
    }

    @Test
    void nobodyDeactivatesThemselves() throws Exception {
        UUID admin = createUser(email("self"), RoleTemplates.ADMIN);

        JsonNode refused = call(
                post("/api/v1/identity/users/{id}/deactivate", admin)
                        .header("Authorization", bearer(admin, List.of(RoleTemplates.ADMIN), "access.user.deactivate")),
                422);

        assertThat(refused.path("error").path("code").asText()).isEqualTo("CANNOT_CHANGE_OWN_ACCESS");
    }

    @Test
    void onlyASuperAdminActsOnASuperAdmin() throws Exception {
        UUID boss = createUser(email("boss"), RoleTemplates.SUPER_ADMIN);

        JsonNode refused = call(
                post("/api/v1/identity/users/{id}/deactivate", boss)
                        .header("Authorization", bearer(me, List.of(RoleTemplates.ADMIN), "access.user.deactivate")),
                422);

        assertThat(refused.path("error").path("code").asText()).isEqualTo("SUPER_ADMIN_ONLY");
    }

    @Test
    void theLastActiveSuperAdminStays() throws Exception {
        UUID last = createUser(email("last"), RoleTemplates.SUPER_ADMIN);
        List<UUID> others = tx.execute(s -> users.findAll().stream()
                .filter(u -> !u.getId().equals(last)
                        && u.getStatus() == UserStatus.ACTIVE
                        && u.hasRole(RoleTemplates.SUPER_ADMIN))
                .peek(UserAccount::deactivate)
                .map(UserAccount::getId)
                .toList());
        try {
            JsonNode refused = call(
                    post("/api/v1/identity/users/{id}/deactivate", last)
                            .header(
                                    "Authorization",
                                    bearer(me, List.of(RoleTemplates.SUPER_ADMIN), "access.user.deactivate")),
                    422);
            assertThat(refused.path("error").path("code").asText()).isEqualTo("LAST_SUPER_ADMIN");
        } finally {
            tx.executeWithoutResult(
                    s -> others.forEach(id -> users.findById(id).orElseThrow().reactivate()));
        }
    }

    @Test
    void deactivateAndReactivate() throws Exception {
        UUID id = createUser(email("toggle"), RoleTemplates.VIEWER);
        String token = bearer(me, List.of(RoleTemplates.ADMIN), "access.user.deactivate");

        assertThat(call(post("/api/v1/identity/users/{id}/deactivate", id).header("Authorization", token), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("DISABLED");
        call(post("/api/v1/identity/users/{id}/deactivate", id).header("Authorization", token), 409);
        assertThat(call(post("/api/v1/identity/users/{id}/reactivate", id).header("Authorization", token), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("ACTIVE");
    }

    @Test
    void theDefaultRolesAreThere() throws Exception {
        JsonNode list =
                call(get("/api/v1/identity/roles").header("Authorization", bearer(me, "access.user.invite")), 200);

        assertThat(list.path("data").findValuesAsText("code"))
                .contains("SUPER_ADMIN", "ADMIN", "MANAGER", "CAMPAIGN_MANAGER", "VIEWER");
        JsonNode catalog =
                call(get("/api/v1/identity/permissions").header("Authorization", bearer(me, "access.role.view")), 200);
        assertThat(catalog.path("data").findValuesAsText("code"))
                .contains("access.user.invite", "system.monitoring.view");
        call(get("/api/v1/identity/permissions").header("Authorization", bearer(me, "access.user.invite")), 403);
    }

    @Test
    void adminsSeeAndEndAnyonesSession() throws Exception {
        String email = email("watched");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        signIn(browser(), email, PASSWORD);

        call(get("/api/v1/identity/sessions").header("Authorization", bearer(me, "access.user.view")), 403);
        JsonNode all =
                call(get("/api/v1/identity/sessions").header("Authorization", bearer(me, "access.session.view")), 200);
        JsonNode theirs = null;
        for (JsonNode s : all.path("data")) {
            if (s.path("userId").asText().equals(id.toString())) {
                theirs = s;
            }
        }
        assertThat(theirs).isNotNull();
        assertThat(theirs.path("userEmail").asText()).isEqualTo(email);

        call(
                delete("/api/v1/identity/sessions/{id}", theirs.path("id").asText())
                        .header("Authorization", bearer(me, "access.session.view")),
                403);
        call(
                delete("/api/v1/identity/sessions/{id}", theirs.path("id").asText())
                        .header("Authorization", bearer(me, "access.session.revoke")),
                204);
        assertThat(sessionsOf(id)).isZero();
    }

    @Test
    void signInHistoryForThePersonAndForAuditors() throws Exception {
        String email = email("history");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        submitLogin(browser(), email, "wrong password!!");
        signIn(browser(), email, PASSWORD);

        JsonNode mine = call(get("/api/v1/identity/me/sign-ins").header("Authorization", bearer(id)), 200);
        assertThat(mine.path("data").findValuesAsText("outcome")).containsExactly("SUCCESS", "WRONG_PASSWORD");

        call(
                get("/api/v1/identity/users/{id}/sign-ins", id).header("Authorization", bearer(me, "access.user.view")),
                403);
        JsonNode audited = call(
                get("/api/v1/identity/users/{id}/sign-ins", id)
                        .header("Authorization", bearer(me, "audit.sign_in.view")),
                200);
        assertThat(audited.path("data")).hasSize(2);
        assertThat(call(get("/api/v1/identity/sign-ins").header("Authorization", bearer(me, "audit.sign_in.view")), 200)
                        .path("data")
                        .size())
                .isPositive();
    }

    @Test
    void peopleChangeTheirOwnNameButNotTheirEmail() throws Exception {
        String email = email("renamer");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        String token = bearer(id);

        JsonNode me = call(
                        put("/api/v1/identity/me")
                                .header("Authorization", token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"  Asha R.  \",\"email\":\"other@example.com\"}"),
                        200)
                .path("data");
        assertThat(me.path("name").asText()).isEqualTo("Asha R.");
        assertThat(me.path("email").asText()).isEqualTo(email);

        call(
                put("/api/v1/identity/me")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \"}"),
                400);
    }
}
