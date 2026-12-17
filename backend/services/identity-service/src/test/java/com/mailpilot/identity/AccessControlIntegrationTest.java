package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.identity.account.domain.PermissionCatalog;
import com.mailpilot.identity.account.domain.RoleTemplates;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * F-03 access control: custom roles, user exceptions, switching permissions off, the rule that nobody
 * gives more than they have, and the access log (project_plan.md 9.7).
 */
class AccessControlIntegrationTest extends IdentityIntegrationTest {

    private static final String ALL_ACCESS_PERMS = "access.role.view,access.role.create,access.role.update,"
            + "access.role.delete,access.role.assign,access.user.view,access.user_permission.view,"
            + "access.user_permission.assign,access.permission.view,access.permission.update,audit.access.view";

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() ? null : json.readTree(body);
    }

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    /** A real Super Admin (the rules look the caller up) and a token as the app would hold it. */
    private record Admin(UUID id, String token) {}

    private Admin superAdmin() {
        UUID id = createUser(email("super"), RoleTemplates.SUPER_ADMIN);
        return new Admin(id, bearer(id, List.of(RoleTemplates.SUPER_ADMIN), ALL_ACCESS_PERMS.split(",")));
    }

    private Admin admin() {
        UUID id = createUser(email("admin"), RoleTemplates.ADMIN);
        return new Admin(id, bearer(id, List.of(RoleTemplates.ADMIN), ALL_ACCESS_PERMS.split(",")));
    }

    private JsonNode createRole(Admin by, String name, Map<String, String> permissions, int status) throws Exception {
        return call(
                withJson(
                        post("/api/v1/identity/roles").header("Authorization", by.token()),
                        Map.of("name", name, "description", "Made by a test", "permissions", permissions)),
                status);
    }

    private List<String> changesOf(String targetId) {
        return jdbc.queryForList(
                "select change || coalesce(':' || permission, '') from permission_change where target_id = ?"
                        + " order by occurred_at, id",
                String.class,
                targetId);
    }

    private long versionOf(UUID userId) {
        return jdbc.queryForObject("select version from user_account where id = ?", Long.class, userId);
    }

    @Test
    void theCatalogIsStoredWithItsStatus() throws Exception {
        Admin admin = admin();
        JsonNode permissions = call(get("/api/v1/identity/permissions").header("Authorization", admin.token()), 200);

        List<String> codes = new ArrayList<>();
        permissions.path("data").forEach(p -> codes.add(p.path("code").asText()));
        assertThat(codes)
                .containsExactlyElementsOf(PermissionCatalog.ALL.stream()
                        .map(PermissionCatalog.Permission::code)
                        .toList());
        JsonNode first = permissions.path("data").get(0);
        assertThat(first.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(first.path("locked").asBoolean()).isTrue(); // access.user.view
    }

    @Test
    void customRolesAreCreatedChangedAndDeletedWithHistory() throws Exception {
        Admin admin = admin();
        String name = "Auditors " + UUID.randomUUID().toString().substring(0, 6);

        JsonNode created =
                createRole(admin, name, Map.of("access.user.view", "ALL"), 201).path("data");
        String id = created.path("id").asText();
        assertThat(created.path("systemRole").asBoolean()).isFalse();
        assertThat(created.path("code").asText()).startsWith("AUDITORS_");

        createRole(admin, name.toUpperCase(), Map.of(), 409); // names are unique, case ignored

        JsonNode changed = call(
                        withJson(
                                put("/api/v1/identity/roles/" + id).header("Authorization", admin.token()),
                                Map.of(
                                        "version", created.path("version").asLong(),
                                        "name", name,
                                        "permissions", Map.of("audit.access.view", "ALL"))),
                        200)
                .path("data");
        assertThat(changed.path("permissions").properties())
                .extracting(Map.Entry::getKey)
                .containsExactly("audit.access.view");

        // A stale version is refused
        call(
                withJson(
                        put("/api/v1/identity/roles/" + id).header("Authorization", admin.token()),
                        Map.of("version", created.path("version").asLong(), "name", name, "permissions", Map.of())),
                409);

        call(delete("/api/v1/identity/roles/" + id).header("Authorization", admin.token()), 204);
        call(get("/api/v1/identity/roles/" + id).header("Authorization", admin.token()), 404);
        assertThat(changesOf(id)) // changes of one request share their time
                .containsExactlyInAnyOrder(
                        "ROLE_CREATED",
                        "ADDED:access.user.view",
                        "ADDED:audit.access.view",
                        "REMOVED:access.user.view",
                        "ROLE_DELETED");

        // The name is free again
        createRole(admin, name, Map.of(), 201);
    }

    @Test
    void defaultRolesCannotBeChangedOrDeleted() throws Exception {
        Admin admin = admin();
        UUID viewer = roleId(RoleTemplates.VIEWER);
        JsonNode refused = call(
                withJson(
                        put("/api/v1/identity/roles/" + viewer).header("Authorization", admin.token()),
                        Map.of("version", 0, "name", "Viewer", "permissions", Map.of())),
                422);
        assertThat(refused.path("error").path("code").asText()).isEqualTo("DEFAULT_ROLE_READ_ONLY");
        call(delete("/api/v1/identity/roles/" + viewer).header("Authorization", admin.token()), 422);
    }

    @Test
    void aRoleSomebodyHoldsCannotBeDeleted() throws Exception {
        Admin admin = admin();
        String id = createRole(admin, "Holders " + UUID.randomUUID(), Map.of(), 201)
                .path("data")
                .path("id")
                .asText();
        UUID user = createUser(email("holder"), RoleTemplates.VIEWER);
        call(
                withJson(
                        put("/api/v1/identity/users/" + user + "/roles").header("Authorization", admin.token()),
                        Map.of("version", versionOf(user), "roleIds", List.of(id))),
                200);

        JsonNode refused = call(delete("/api/v1/identity/roles/" + id).header("Authorization", admin.token()), 409);
        assertThat(refused.path("error").path("code").asText()).isEqualTo("ROLE_IN_USE");
        assertThat(refused.path("error").path("message").asText()).contains("Test holder");
    }

    @Test
    void nobodyGivesMoreThanTheyHave() throws Exception {
        Admin admin = admin(); // everything except system.*
        JsonNode refused =
                createRole(admin, "Too much " + UUID.randomUUID(), Map.of("system.monitoring.view", "ALL"), 422);
        assertThat(refused.path("error").path("code").asText()).isEqualTo("PERMISSION_NOT_HELD");
        assertThat(refused.path("error").path("details").get(0).path("field").asText())
                .isEqualTo("system.monitoring.view");

        createRole(admin, "Bad " + UUID.randomUUID(), Map.of("audience.contact.fly", "ALL"), 422);
        createRole(admin, "Own " + UUID.randomUUID(), Map.of("access.user.view", "OWN"), 422); // no OWN scope

        // A Super Admin may make such a role, but an Admin may not hand it out, nor grant it as an exception
        Admin root = superAdmin();
        String monitoring = createRole(
                        root, "Monitoring " + UUID.randomUUID(), Map.of("system.monitoring.view", "ALL"), 201)
                .path("data")
                .path("id")
                .asText();
        UUID user = createUser(email("target"), RoleTemplates.VIEWER);
        JsonNode exceeds = call(
                withJson(
                        put("/api/v1/identity/users/" + user + "/roles").header("Authorization", admin.token()),
                        Map.of("version", versionOf(user), "roleIds", List.of(monitoring))),
                422);
        assertThat(exceeds.path("error").path("code").asText()).isEqualTo("ROLE_EXCEEDS_YOUR_ACCESS");
        call(
                withJson(
                        put("/api/v1/identity/users/" + user + "/permissions").header("Authorization", admin.token()),
                        Map.of(
                                "version",
                                versionOf(user),
                                "overrides",
                                List.of(Map.of("permission", "system.monitoring.view", "effect", "GRANT")))),
                422);
    }

    @Test
    void ownAccessAndTheLastSuperAdminAreProtected() throws Exception {
        Admin root = superAdmin();
        call(
                withJson(
                        put("/api/v1/identity/users/" + root.id() + "/roles").header("Authorization", root.token()),
                        Map.of("version", versionOf(root.id()), "roleIds", List.of(roleId(RoleTemplates.VIEWER)))),
                422);

        Admin admin = admin();
        JsonNode superOnly = call(
                withJson(
                        put("/api/v1/identity/users/" + root.id() + "/roles").header("Authorization", admin.token()),
                        Map.of("version", versionOf(root.id()), "roleIds", List.of(roleId(RoleTemplates.VIEWER)))),
                422);
        assertThat(superOnly.path("error").path("code").asText()).isEqualTo("SUPER_ADMIN_ONLY");
    }

    @Test
    void aDenyBeatsTheRolesAndAGrantAddsWithinMinutes() throws Exception {
        Admin root = superAdmin();
        String email = email("worker");
        UUID worker = createUser(email, RoleTemplates.ADMIN);

        JsonNode access = call(
                        withJson(
                                put("/api/v1/identity/users/" + worker + "/permissions")
                                        .header("Authorization", root.token()),
                                Map.of(
                                        "version",
                                        versionOf(worker),
                                        "overrides",
                                        List.of(
                                                Map.of("permission", "access.user.invite", "effect", "DENY"),
                                                Map.of(
                                                        "permission",
                                                        "system.monitoring.view",
                                                        "effect",
                                                        "GRANT",
                                                        "scope",
                                                        "ALL")))),
                        200)
                .path("data");
        assertThat(access.path("effective").has("access.user.invite")).isFalse();
        assertThat(access.path("effective").path("system.monitoring.view").asText())
                .isEqualTo("ALL");
        assertThat(access.path("overrides")).hasSize(2);

        JsonNode claims = signIn(browser(), email, PASSWORD).accessClaims();
        List<String> perms = new ArrayList<>();
        claims.path("perms").forEach(p -> perms.add(p.asText()));
        assertThat(perms).contains("system.monitoring.view", "access.user.view").doesNotContain("access.user.invite");

        assertThat(changesOf(worker.toString()))
                .containsExactlyInAnyOrder("DENIED:access.user.invite", "GRANTED:system.monitoring.view");
    }

    /** Collections the entity events do not see go to the audit log as one entry per changed user (F-05). */
    @Test
    void accessChangesAreSentToTheAuditLog() throws Exception {
        Admin root = superAdmin();
        UUID user = createUser(email("audited"), RoleTemplates.VIEWER);
        String role = createRole(root, "Audited " + UUID.randomUUID(), Map.of(), 201)
                .path("data")
                .path("id")
                .asText();
        call(
                withJson(
                        put("/api/v1/identity/users/" + user + "/roles").header("Authorization", root.token()),
                        Map.of("version", versionOf(user), "roleIds", List.of(role))),
                200);
        call(
                withJson(
                        put("/api/v1/identity/users/" + user + "/permissions").header("Authorization", root.token()),
                        Map.of(
                                "version",
                                versionOf(user),
                                "overrides",
                                List.of(Map.of("permission", "access.user.invite", "effect", "DENY")))),
                200);

        assertThat(jdbc.queryForList(
                        "select payload::text from identity_outbox_event"
                                + " where subject = 'notification/security.access_changed' and payload::text like ?",
                        String.class,
                        "%" + user + "%"))
                .as("the person is told: once for roles, once for exceptions")
                .hasSize(2)
                .anySatisfy(p -> assertThat(p).contains("\"what\": \"roles\""))
                .anySatisfy(p -> assertThat(p).contains("\"what\": \"exceptions\""));

        List<JsonNode> events = new ArrayList<>();
        for (String payload : jdbc.queryForList(
                "select payload::text from identity_outbox_event where event_type = 'audit.entity.changed.v1'"
                        + " and subject = ? order by occurred_at, id",
                String.class,
                "useraccess/" + user)) {
            events.add(json.readTree(payload));
        }
        assertThat(events).hasSize(2);
        assertThat(events).allSatisfy(e -> {
            assertThat(e.path("action").asText()).isEqualTo("UPDATE");
            assertThat(e.path("actorId").asText()).isEqualTo(root.id().toString());
        });
        String all = events.toString();
        assertThat(all)
                .contains("Viewer")
                .contains("Audited ")
                .contains("access.user.invite")
                .contains("DENY");
    }

    @Test
    void anInactivePermissionIsHeldByNobody() throws Exception {
        Admin root = superAdmin();
        String email = email("root2");
        createUser(email, RoleTemplates.SUPER_ADMIN);
        String code = "audit.sign_in.view";
        try {
            JsonNode off = call(
                    withJson(
                            put("/api/v1/identity/permissions/" + code + "/status")
                                    .header("Authorization", root.token()),
                            Map.of("status", "INACTIVE")),
                    200);
            assertThat(off.path("data").path("status").asText()).isEqualTo("INACTIVE");

            List<String> perms = new ArrayList<>();
            signIn(browser(), email, PASSWORD).accessClaims().path("perms").forEach(p -> perms.add(p.asText()));
            assertThat(perms).contains("audit.access.view").doesNotContain(code);
            assertThat(changesOf(code)).containsExactly("DEACTIVATED:" + code);
        } finally {
            call(
                    withJson(
                            put("/api/v1/identity/permissions/" + code + "/status")
                                    .header("Authorization", root.token()),
                            Map.of("status", "ACTIVE")),
                    200);
        }

        // Switching off the access module could lock everybody out
        JsonNode locked = call(
                withJson(
                        put("/api/v1/identity/permissions/access.permission.update/status")
                                .header("Authorization", root.token()),
                        Map.of("status", "INACTIVE")),
                422);
        assertThat(locked.path("error").path("code").asText()).isEqualTo("PERMISSION_LOCKED");
    }

    @Test
    void refusedRequestsAreInTheAccessLog() throws Exception {
        UUID viewer = createUser(email("curious"), RoleTemplates.VIEWER);
        call(
                post("/api/v1/identity/roles")
                        .header("Authorization", bearer(viewer, "access.role.view"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"permissions\":{}}"),
                403);
        call(get("/api/v1/identity/permission-changes"), 401);

        Admin admin = admin();
        JsonNode log = call(
                get("/api/v1/identity/access-events")
                        .param("filter", "userId:eq:" + viewer)
                        .header("Authorization", admin.token()),
                200);
        assertThat(log.path("data")).hasSize(1);
        JsonNode event = log.path("data").get(0);
        assertThat(event.path("outcome").asText()).isEqualTo("DENIED");
        assertThat(event.path("method").asText()).isEqualTo("POST");
        assertThat(event.path("path").asText()).isEqualTo("/api/v1/identity/roles");
        assertThat(event.path("permission").asText()).isEqualTo("access.role.create");
        assertThat(event.path("userName").asText()).isEqualTo("Test curious");

        JsonNode anonymous = call(
                get("/api/v1/identity/access-events")
                        .param("filter", "outcome:eq:UNAUTHENTICATED")
                        .header("Authorization", admin.token()),
                200);
        assertThat(anonymous.path("data").get(0).path("path").asText())
                .isEqualTo("/api/v1/identity/permission-changes");

        // The log itself needs audit.access.view
        call(get("/api/v1/identity/access-events").header("Authorization", bearer(viewer, "access.role.view")), 403);
    }
}
