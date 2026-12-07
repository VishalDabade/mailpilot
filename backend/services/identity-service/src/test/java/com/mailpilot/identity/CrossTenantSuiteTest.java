package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import com.mailpilot.common.test.CrossTenantChecks;
import com.mailpilot.common.test.CrossTenantChecks.Endpoint;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.session.application.SessionRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Cross-tenant suite for identity-service (B-11 gate). Every endpoint is listed with how it is isolated;
 * company B, holding every permission, tries each by-id endpoint on company A's records; company
 * accounts are refused on every staff endpoint; every table with tenant_id is guarded or exempted.
 */
@MailPilotIntegrationTest
@Tag("cross-tenant")
class CrossTenantSuiteTest {

    /** How an endpoint keeps companies apart. */
    enum Isolation {
        /** Works on the caller's own company, taken from the token. */
        COMPANY,
        /** Names a record by id; another company's id must be "not found". */
        BY_ID,
        /** MailPilot staff only ({@code platform.*} permission). */
        STAFF,
        /** The signed-in person's own account; no company permission needed. */
        SELF
    }

    private static final Map<String, Isolation> ENDPOINTS = Map.ofEntries(
            Map.entry("GET /api/v1/identity/me", Isolation.SELF),
            Map.entry("GET /api/v1/identity/me/mfa", Isolation.SELF),
            Map.entry("POST /api/v1/identity/me/mfa/recovery-codes:regenerate", Isolation.SELF),
            Map.entry("POST /api/v1/identity/me/mfa/totp:confirm", Isolation.SELF),
            Map.entry("POST /api/v1/identity/me/mfa/totp:enroll", Isolation.SELF),
            Map.entry("POST /api/v1/identity/me/mfa:disable", Isolation.SELF),
            Map.entry("GET /api/v1/identity/me/sessions", Isolation.SELF),
            Map.entry("POST /api/v1/identity/me/sessions:end-others", Isolation.SELF),
            Map.entry("POST /api/v1/identity/me/sessions/{id}:end", Isolation.BY_ID),
            Map.entry("GET /api/v1/identity/permissions", Isolation.COMPANY),
            Map.entry("GET /api/v1/identity/roles", Isolation.COMPANY),
            Map.entry("POST /api/v1/identity/roles", Isolation.COMPANY),
            Map.entry("PATCH /api/v1/identity/roles/{id}", Isolation.BY_ID),
            Map.entry("DELETE /api/v1/identity/roles/{id}", Isolation.BY_ID),
            Map.entry("GET /api/v1/identity/security-policy", Isolation.COMPANY),
            Map.entry("PUT /api/v1/identity/security-policy", Isolation.COMPANY),
            Map.entry("GET /api/v1/identity/users", Isolation.COMPANY),
            Map.entry("GET /api/v1/identity/users/{id}", Isolation.BY_ID),
            Map.entry("PATCH /api/v1/identity/users/{id}", Isolation.BY_ID),
            Map.entry("PUT /api/v1/identity/users/{id}/role-assignments", Isolation.BY_ID),
            Map.entry("POST /api/v1/identity/users/{id}/mfa:reset", Isolation.BY_ID),
            Map.entry("POST /api/v1/identity/users/{id}:activate", Isolation.BY_ID),
            Map.entry("POST /api/v1/identity/users/{id}:deactivate", Isolation.BY_ID),
            Map.entry("POST /api/v1/identity/invitations", Isolation.COMPANY),
            Map.entry("POST /api/v1/identity/invitations/{userId}:resend", Isolation.BY_ID),
            Map.entry("POST /api/v1/identity/invitations/{userId}:revoke", Isolation.BY_ID),
            Map.entry("GET /api/v1/identity/teams", Isolation.COMPANY),
            Map.entry("POST /api/v1/identity/teams", Isolation.COMPANY),
            Map.entry("PATCH /api/v1/identity/teams/{id}", Isolation.BY_ID),
            Map.entry("DELETE /api/v1/identity/teams/{id}", Isolation.BY_ID),
            Map.entry("PUT /api/v1/identity/teams/{id}/members", Isolation.BY_ID),
            Map.entry("GET /api/v1/identity/admin/platform-roles", Isolation.STAFF),
            Map.entry("GET /api/v1/identity/admin/platform-sign-ins", Isolation.STAFF),
            Map.entry("GET /api/v1/identity/admin/platform-users", Isolation.STAFF),
            Map.entry("POST /api/v1/identity/admin/platform-users", Isolation.STAFF),
            Map.entry("GET /api/v1/identity/admin/platform-users/{id}", Isolation.STAFF),
            Map.entry("POST /api/v1/identity/admin/platform-users/{id}/invitation:resend", Isolation.STAFF),
            Map.entry("POST /api/v1/identity/admin/platform-users/{id}:activate", Isolation.STAFF),
            Map.entry("POST /api/v1/identity/admin/platform-users/{id}:deactivate", Isolation.STAFF),
            Map.entry("PUT /api/v1/identity/admin/platform-users/{id}/role", Isolation.STAFF),
            Map.entry("GET /api/v1/identity/admin/tenants/{tenantId}/sign-ins", Isolation.STAFF),
            Map.entry("GET /api/v1/identity/admin/tenants/{tenantId}/users", Isolation.STAFF));

    /** Tables with tenant_id that the SQL guard does not police, and why that is safe. */
    private static final Map<String, String> UNGUARDED = Map.of(
            "outbox_event",
            "Event outbox: written with the request's tenant and relayed for every company by the relay job; no API reads it.",
            "user_account",
            "People are looked up across companies at sign-in, and MailPilot staff have no company. Company APIs"
                    + " filter by tenant; the BY_ID probes below prove it.",
            "role",
            "Rows with no tenant are the system role templates every company shares. Company APIs filter by"
                    + " tenant; the BY_ID probes below prove it.");

    private static final String PASSWORD = "Isolated#Walls42";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TenantTableRegistry guarded;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    SessionRegistry sessions;

    private List<Endpoint> endpoints() {
        return CrossTenantChecks.endpoints(mappings);
    }

    private String admin(UUID tenant, UUID user) {
        return TestJwt.tenantUser(tenant, user)
                .roles(SystemRoles.TENANT_OWNER)
                .perms(CrossTenantChecks.companyPermissions(endpoints()))
                .bearer();
    }

    @Test
    void everyEndpointIsListedWithItsIsolation() {
        Set<String> actual = endpoints().stream().map(Endpoint::key).collect(Collectors.toCollection(TreeSet::new));
        Set<String> unlisted = new TreeSet<>(actual);
        unlisted.removeAll(ENDPOINTS.keySet());
        Set<String> gone = new TreeSet<>(ENDPOINTS.keySet());
        gone.removeAll(actual);
        assertThat(unlisted)
                .as("new endpoints: add them to ENDPOINTS with their isolation")
                .isEmpty();
        assertThat(gone).as("listed endpoints that no longer exist").isEmpty();
    }

    @Test
    void permissionsMatchTheIsolation() {
        List<String> wrong = new ArrayList<>();
        for (Endpoint e : endpoints()) {
            Isolation iso = ENDPOINTS.get(e.key());
            if (iso == Isolation.STAFF && !e.staffOnly()) {
                wrong.add(e.key() + " is staff-only but does not require a platform.* permission");
            }
            if ((iso == Isolation.COMPANY || iso == Isolation.BY_ID)
                    && !"/api/v1/identity/me/sessions/{id}:end".equals(e.path())
                    && (e.permission() == null || e.staffOnly())) {
                wrong.add(e.key() + " is a company endpoint but requires no company permission");
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void everyTableWithATenantIsProtected() {
        assertThat(CrossTenantChecks.tableProtectionProblems(jdbc, guarded, UNGUARDED))
                .isEmpty();
    }

    @Test
    void companyAccountsAreRefusedOnEveryStaffEndpoint() throws Exception {
        UUID tenant = UuidV7.next();
        List<Endpoint> all = endpoints();
        // Even a token that (wrongly) carried staff permissions must not open the console APIs.
        String token = TestJwt.tenantUser(tenant)
                .perms(concat(CrossTenantChecks.companyPermissions(all), CrossTenantChecks.staffPermissions(all)))
                .bearer();
        Map<String, Integer> notRefused = new LinkedHashMap<>();
        for (Endpoint e : all) {
            if (ENDPOINTS.get(e.key()) == Isolation.STAFF) {
                int s = mvc.perform(e.request(e.samplePath(), token))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                if (s != 403) {
                    notRefused.put(e.key(), s);
                }
            }
        }
        assertThat(notRefused).isEmpty();
    }

    @Test
    void staffAccountsCannotUseCompanyEndpoints() throws Exception {
        List<Endpoint> all = endpoints();
        String staff = TestJwt.platformUser()
                .perms(concat(CrossTenantChecks.companyPermissions(all), CrossTenantChecks.staffPermissions(all)))
                .bearer();
        Map<String, Integer> wrong = new LinkedHashMap<>();
        for (Endpoint e : all) {
            Isolation iso = ENDPOINTS.get(e.key());
            if (iso == Isolation.COMPANY || iso == Isolation.BY_ID) {
                int s = mvc.perform(e.request(e.samplePath(), staff))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                if (s < 400 || s >= 500) {
                    wrong.put(e.key(), s);
                }
            }
        }
        assertThat(wrong)
                .as("company endpoints must refuse staff tokens with a 4xx, never succeed or fail with 5xx")
                .isEmpty();
    }

    /** Company A's records that company B will reach for. */
    private record CompanyA(UUID tenant, UserAccount owner, UUID invitee, UUID role, UUID team, UUID session) {}

    private CompanyA companyA() throws Exception {
        UUID tenant = UuidV7.next();
        UserAccount owner = provisioning
                .createTenantUser(
                        tenant,
                        "a-" + UUID.randomUUID() + "@a.test",
                        "Alice A",
                        PASSWORD,
                        SystemRoles.TENANT_OWNER,
                        null)
                .orElseThrow();
        String token = admin(tenant, owner.getId());
        UUID role = id(mvc.perform(post("/api/v1/identity/roles")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name",
                                "A readers",
                                "grants",
                                List.of(Map.of("permission", "user.view", "scope", "ALL"))))))
                .andExpect(status().isCreated())
                .andReturn());
        UUID team = id(mvc.perform(post("/api/v1/identity/teams")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "A team"))))
                .andExpect(status().isCreated())
                .andReturn());
        UUID invitee = id(mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email",
                                "i-" + UUID.randomUUID() + "@a.test",
                                "name",
                                "Ivy Invitee",
                                "roles",
                                List.of(Map.of("roleId", role.toString()))))))
                .andExpect(status().isCreated())
                .andReturn());
        UUID session = sessions.register(owner.getId(), "a-browser-" + UUID.randomUUID(), "10.9.0.1", "JUnit");
        return new CompanyA(tenant, owner, invitee, role, team, session);
    }

    private UUID id(MvcResult result) throws Exception {
        return UUID.fromString(json.readTree(result.getResponse().getContentAsString())
                .at("/data/id")
                .asText());
    }

    @Test
    void anotherCompanyCannotReachCompanyARecordsById() throws Exception {
        CompanyA a = companyA();
        UUID tenantB = UuidV7.next();
        UserAccount ownerB = provisioning
                .createTenantUser(
                        tenantB,
                        "b-" + UUID.randomUUID() + "@b.test",
                        "Bob B",
                        PASSWORD,
                        SystemRoles.TENANT_OWNER,
                        null)
                .orElseThrow();
        String b = admin(tenantB, ownerB.getId());

        String roleBody = json.writeValueAsString(
                Map.of("name", "Taken over", "grants", List.of(Map.of("permission", "user.manage", "scope", "ALL"))));
        String assignBody =
                json.writeValueAsString(List.of(Map.of("roleId", a.role().toString())));
        String membersBody = json.writeValueAsString(
                List.of(Map.of("userId", a.owner().getId().toString())));
        Map<String, Probe> probes = new LinkedHashMap<>();
        probes.put("POST /api/v1/identity/me/sessions/{id}:end", new Probe(a.session(), null));
        probes.put("PATCH /api/v1/identity/roles/{id}", new Probe(a.role(), roleBody));
        probes.put("DELETE /api/v1/identity/roles/{id}", new Probe(a.role(), null));
        probes.put("GET /api/v1/identity/users/{id}", new Probe(a.owner().getId(), null));
        probes.put("PATCH /api/v1/identity/users/{id}", new Probe(a.owner().getId(), "{\"name\":\"Taken over\"}"));
        probes.put(
                "PUT /api/v1/identity/users/{id}/role-assignments",
                new Probe(a.owner().getId(), assignBody));
        probes.put(
                "POST /api/v1/identity/users/{id}/mfa:reset",
                new Probe(a.owner().getId(), null));
        probes.put("POST /api/v1/identity/users/{id}:activate", new Probe(a.invitee(), null));
        probes.put(
                "POST /api/v1/identity/users/{id}:deactivate",
                new Probe(a.owner().getId(), null));
        probes.put("POST /api/v1/identity/invitations/{userId}:resend", new Probe(a.invitee(), null));
        probes.put("POST /api/v1/identity/invitations/{userId}:revoke", new Probe(a.invitee(), null));
        probes.put("PATCH /api/v1/identity/teams/{id}", new Probe(a.team(), "{\"name\":\"Taken over\"}"));
        probes.put("DELETE /api/v1/identity/teams/{id}", new Probe(a.team(), null));
        probes.put("PUT /api/v1/identity/teams/{id}/members", new Probe(a.team(), membersBody));

        Set<String> byId = ENDPOINTS.entrySet().stream()
                .filter(e -> e.getValue() == Isolation.BY_ID)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(new TreeSet<>(probes.keySet()))
                .as("every BY_ID endpoint has a probe")
                .isEqualTo(byId);

        Map<String, Integer> leaked = new LinkedHashMap<>();
        for (Map.Entry<String, Probe> p : probes.entrySet()) {
            String method = p.getKey().substring(0, p.getKey().indexOf(' '));
            String path = p.getKey()
                    .substring(p.getKey().indexOf(' ') + 1)
                    .replaceAll("\\{[^}]+}", p.getValue().id().toString());
            Endpoint e = new Endpoint(method, path, null);
            var request = e.request(path, b);
            if (p.getValue().body() != null) {
                request.content(p.getValue().body());
            }
            int s = mvc.perform(request).andReturn().getResponse().getStatus();
            if (s != 404) {
                leaked.put(p.getKey(), s);
            }
        }
        assertThat(leaked).as("company B must get 404 for company A's records").isEmpty();

        // Company A's records are untouched.
        String tokenA = admin(a.tenant(), a.owner().getId());
        JsonNode owner = data(get("/api/v1/identity/users/" + a.owner().getId()), tokenA);
        assertThat(owner.get("name").asText()).isEqualTo("Alice A");
        assertThat(owner.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(ids(data(get("/api/v1/identity/roles"), tokenA)))
                .contains(a.role().toString());
        assertThat(ids(data(get("/api/v1/identity/teams"), tokenA)))
                .contains(a.team().toString());
        assertThat(data(get("/api/v1/identity/users/" + a.invitee()), tokenA)
                        .get("status")
                        .asText())
                .isEqualTo("INVITED");
        assertThat(sessions.isEnded(a.session())).isFalse();

        // And company B's lists show none of them.
        String all = mvc.perform(get("/api/v1/identity/users?size=200").header("Authorization", b))
                        .andReturn()
                        .getResponse()
                        .getContentAsString()
                + mvc.perform(get("/api/v1/identity/roles").header("Authorization", b))
                        .andReturn()
                        .getResponse()
                        .getContentAsString()
                + mvc.perform(get("/api/v1/identity/teams").header("Authorization", b))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(all)
                .doesNotContain(a.owner().getId().toString())
                .doesNotContain(a.invitee().toString())
                .doesNotContain(a.role().toString())
                .doesNotContain(a.team().toString());
    }

    private record Probe(UUID id, String body) {}

    private JsonNode data(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String token)
            throws Exception {
        return json.readTree(mvc.perform(request.header("Authorization", token))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .get("data");
    }

    private static List<String> ids(JsonNode list) {
        List<String> ids = new ArrayList<>();
        list.forEach(n -> ids.add(n.get("id").asText()));
        return ids;
    }

    private static String[] concat(String[] a, String[] b) {
        String[] all = new String[a.length + b.length];
        System.arraycopy(a, 0, all, 0, a.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }
}
