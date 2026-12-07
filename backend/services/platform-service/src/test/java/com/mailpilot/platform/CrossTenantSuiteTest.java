package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import com.mailpilot.common.test.CrossTenantChecks;
import com.mailpilot.common.test.CrossTenantChecks.Endpoint;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidV7;
import java.time.Instant;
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
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Cross-tenant suite for platform-service (B-11 gate): every endpoint listed with its isolation, company B
 * (holding every permission) tries each by-id endpoint on company A's records, company accounts are
 * refused on staff endpoints and staff on company endpoints, and every tenant table is guarded.
 */
@MailPilotIntegrationTest
@Tag("cross-tenant")
class CrossTenantSuiteTest {

    enum Isolation {
        /** Works on the caller's own company, taken from the token. */
        COMPANY,
        /** Names a record by id; another company's id must be "not found". */
        BY_ID,
        /** MailPilot staff only ({@code platform.*} permission). */
        STAFF,
        /** The same for every signed-in caller and holds no company data (the public plan catalogue). */
        SHARED
    }

    private static final Map<String, Isolation> ENDPOINTS = Map.ofEntries(
            Map.entry("GET /api/v1/platform/company-settings", Isolation.COMPANY),
            Map.entry("PUT /api/v1/platform/company-settings", Isolation.COMPANY),
            Map.entry("GET /api/v1/platform/organization", Isolation.COMPANY),
            Map.entry("PATCH /api/v1/platform/organization", Isolation.COMPANY),
            Map.entry("GET /api/v1/platform/plans", Isolation.SHARED),
            Map.entry("GET /api/v1/platform/subscription", Isolation.COMPANY),
            Map.entry("GET /api/v1/platform/usage", Isolation.COMPANY),
            Map.entry("POST /api/v1/platform/usage/reservations", Isolation.COMPANY),
            Map.entry("POST /api/v1/platform/usage/reservations/{reference}:confirm", Isolation.BY_ID),
            Map.entry("POST /api/v1/platform/usage/reservations/{reference}:release", Isolation.BY_ID),
            Map.entry("GET /api/v1/platform/workspaces", Isolation.COMPANY),
            Map.entry("POST /api/v1/platform/workspaces", Isolation.COMPANY),
            Map.entry("PATCH /api/v1/platform/workspaces/{id}", Isolation.BY_ID),
            Map.entry("DELETE /api/v1/platform/workspaces/{id}", Isolation.BY_ID),
            Map.entry("GET /api/v1/platform/admin/plans", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/plans", Isolation.STAFF),
            Map.entry("GET /api/v1/platform/admin/plans/catalogue", Isolation.STAFF),
            Map.entry("GET /api/v1/platform/admin/plans/{id}", Isolation.STAFF),
            Map.entry("PUT /api/v1/platform/admin/plans/{id}", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/plans/{id}:archive", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/plans/{id}:restore", Isolation.STAFF),
            Map.entry("GET /api/v1/platform/admin/settings", Isolation.STAFF),
            Map.entry("PUT /api/v1/platform/admin/settings", Isolation.STAFF),
            Map.entry("GET /api/v1/platform/admin/tenants", Isolation.STAFF),
            Map.entry("GET /api/v1/platform/admin/tenants/{id}", Isolation.STAFF),
            Map.entry("GET /api/v1/platform/admin/tenants/{id}/usage", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/tenants/{id}/subscription:change-plan", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/tenants/{id}/subscription:extend-trial", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/tenants/{id}:close", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/tenants/{id}:reactivate", Isolation.STAFF),
            Map.entry("POST /api/v1/platform/admin/tenants/{id}:suspend", Isolation.STAFF));

    private static final Map<String, String> UNGUARDED = Map.of(
            "outbox_event",
            "Event outbox: written with the request's tenant and relayed for every company by the relay job; no API reads it.");

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    TenantTableRegistry guarded;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private List<Endpoint> endpoints() {
        return CrossTenantChecks.endpoints(mappings);
    }

    private String admin(UUID tenant) {
        return TestJwt.tenantUser(tenant)
                .perms(CrossTenantChecks.companyPermissions(endpoints()))
                .bearer();
    }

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
                        "trace-cross-tenant",
                        json.valueToTree(payload))))
                .isEqualTo(1);
        return tenant;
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
            if ((iso == Isolation.COMPANY || iso == Isolation.BY_ID) && (e.permission() == null || e.staffOnly())) {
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
        List<Endpoint> all = endpoints();
        String token = TestJwt.tenantUser(UuidV7.next())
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
                if (s != 403) {
                    wrong.put(e.key(), s);
                }
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void anotherCompanyCannotReachCompanyARecordsById() throws Exception {
        UUID a = provisioned("Company A");
        UUID b = provisioned("Company B");
        String tokenA = admin(a);
        String tokenB = admin(b);

        // The trial plan allows one workspace, so company B reaches for company A's default one.
        UUID workspace = UUID.fromString(data(get("/api/v1/platform/workspaces"), tokenA)
                .get(0)
                .get("id")
                .asText());
        String nameA = data(get("/api/v1/platform/workspaces"), tokenA)
                .get(0)
                .get("name")
                .asText();
        String reference = "ref-" + UUID.randomUUID();
        int reserved = mvc.perform(post("/api/v1/platform/usage/reservations")
                        .header(
                                "Authorization",
                                TestJwt.service(a).perms("usage.reserve").bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"metric\":\"EMAILS_PER_CYCLE\",\"amount\":3,\"reference\":\"" + reference + "\"}"))
                .andReturn()
                .getResponse()
                .getStatus();
        assertThat(reserved).as("company A reserves usage").isBetween(200, 201);

        Map<String, String[]> probes = new LinkedHashMap<>();
        probes.put("PATCH /api/v1/platform/workspaces/{id}", new String[] {
            workspace.toString(), "{\"name\":\"Taken over\",\"timeZone\":\"UTC\",\"locale\":\"en\"}"
        });
        probes.put("DELETE /api/v1/platform/workspaces/{id}", new String[] {workspace.toString(), null});
        probes.put(
                "POST /api/v1/platform/usage/reservations/{reference}:confirm",
                new String[] {reference, "{\"used\":3}"});
        probes.put("POST /api/v1/platform/usage/reservations/{reference}:release", new String[] {reference, null});

        Set<String> byId = ENDPOINTS.entrySet().stream()
                .filter(e -> e.getValue() == Isolation.BY_ID)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(new TreeSet<>(probes.keySet()))
                .as("every BY_ID endpoint has a probe")
                .isEqualTo(byId);

        Map<String, Integer> leaked = new LinkedHashMap<>();
        for (Map.Entry<String, String[]> p : probes.entrySet()) {
            String method = p.getKey().substring(0, p.getKey().indexOf(' '));
            String path = p.getKey().substring(p.getKey().indexOf(' ') + 1).replaceAll("\\{[^}]+}", p.getValue()[0]);
            // Reservations are made by MailPilot services, so company B's service token reaches for them.
            String token = path.contains("/reservations/")
                    ? TestJwt.service(b).perms("usage.reserve").bearer()
                    : tokenB;
            var request = new Endpoint(method, path, null).request(path, token);
            if (p.getValue()[1] != null) {
                request.content(p.getValue()[1]);
            }
            int s = mvc.perform(request).andReturn().getResponse().getStatus();
            if (s != 404) {
                leaked.put(p.getKey(), s);
            }
        }
        assertThat(leaked).as("company B must get 404 for company A's records").isEmpty();

        // Company A's records are untouched.
        JsonNode workspaces = data(get("/api/v1/platform/workspaces"), tokenA);
        assertThat(workspaces.toString()).contains(workspace.toString()).contains(nameA);
        int confirmed = mvc.perform(post("/api/v1/platform/usage/reservations/" + reference + ":confirm")
                        .header(
                                "Authorization",
                                TestJwt.service(a).perms("usage.reserve").bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"used\":3}"))
                .andReturn()
                .getResponse()
                .getStatus();
        assertThat(confirmed).as("company A's reservation is still open").isEqualTo(200);

        // Company B sees none of company A's data, and its writes land on its own row only.
        String seenByB = mvc.perform(get("/api/v1/platform/workspaces").header("Authorization", tokenB))
                        .andReturn()
                        .getResponse()
                        .getContentAsString()
                + mvc.perform(get("/api/v1/platform/organization").header("Authorization", tokenB))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(seenByB).doesNotContain(workspace.toString()).doesNotContain("Company A");
        JsonNode settingsB = data(get("/api/v1/platform/company-settings"), tokenB);
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "timeZone", "Europe/Paris",
                                "locale", "fr",
                                "currency", "EUR",
                                "dateFormat", "DD/MM/YYYY",
                                "version", settingsB.get("version").asLong()))))
                .andExpect(status().isOk());
        assertThat(data(get("/api/v1/platform/company-settings"), tokenA)
                        .get("timeZone")
                        .asText())
                .isEqualTo("Asia/Kolkata");
    }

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

    private static String[] concat(String[] a, String[] b) {
        String[] all = new String[a.length + b.length];
        System.arraycopy(a, 0, all, 0, a.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }
}
