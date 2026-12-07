package com.mailpilot.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Cross-tenant suite for audit-service (B-11 gate). */
@MailPilotIntegrationTest
@Tag("cross-tenant")
class CrossTenantSuiteTest {

    enum Isolation {
        COMPANY,
        BY_ID,
        STAFF
    }

    private static final Map<String, Isolation> ENDPOINTS = Map.of(
            "GET /api/v1/audit/events", Isolation.COMPANY,
            "GET /api/v1/audit/events/{id}", Isolation.BY_ID,
            "GET /api/v1/audit/admin/events", Isolation.STAFF,
            "GET /api/v1/audit/admin/events/{id}", Isolation.STAFF);

    private static final Map<String, String> UNGUARDED = Map.of(
            "outbox_event",
            "Event outbox (unused by audit-service today, created by the shared events schema); no API reads it.");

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

    @Test
    void everyEndpointIsListedAndPermissionsMatch() {
        Set<String> actual = endpoints().stream().map(Endpoint::key).collect(Collectors.toCollection(TreeSet::new));
        assertThat(actual).isEqualTo(new TreeSet<>(ENDPOINTS.keySet()));
        for (Endpoint e : endpoints()) {
            boolean staff = ENDPOINTS.get(e.key()) == Isolation.STAFF;
            assertThat(e.permission()).as(e.key()).isNotNull();
            assertThat(e.staffOnly()).as(e.key()).isEqualTo(staff);
        }
    }

    @Test
    void everyTableWithATenantIsProtected() {
        assertThat(CrossTenantChecks.tableProtectionProblems(jdbc, guarded, UNGUARDED))
                .isEmpty();
    }

    @Test
    void companiesAndStaffStayOnTheirSide() throws Exception {
        List<Endpoint> all = endpoints();
        String[] perms = concat(CrossTenantChecks.companyPermissions(all), CrossTenantChecks.staffPermissions(all));
        String company = TestJwt.tenantUser(UuidV7.next()).perms(perms).bearer();
        String staff = TestJwt.platformUser().perms(perms).bearer();
        Map<String, Integer> wrong = new LinkedHashMap<>();
        for (Endpoint e : all) {
            String token = ENDPOINTS.get(e.key()) == Isolation.STAFF ? company : staff;
            int s = mvc.perform(e.request(e.samplePath(), token))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            if (s != 403) {
                wrong.put(e.key(), s);
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void anotherCompanyCannotReadCompanyARecords() throws Exception {
        UUID a = UuidV7.next();
        UUID b = UuidV7.next();
        Map<String, Object> payload = Map.of(
                "action", "identity.user.invited",
                "entityType", "UserAccount",
                "entityId", UUID.randomUUID().toString(),
                "actorType", "TENANT",
                "actorName", "Alice A",
                "changes", Map.of());
        EventEnvelope event = new EventEnvelope(
                UuidV7.next(),
                "AuditableActionPerformed",
                1,
                Instant.now(),
                "UserAccount",
                UUID.randomUUID(),
                a,
                null,
                UUID.randomUUID(),
                "trace-cross-tenant",
                json.valueToTree(payload));
        assertThat(dispatcher.dispatch(event)).isEqualTo(1);
        String tokenA = TestJwt.tenantUser(a).perms("audit.view").bearer();
        String tokenB = TestJwt.tenantUser(b).perms("audit.view").bearer();

        mvc.perform(get("/api/v1/audit/events/" + event.eventId()).header("Authorization", tokenA))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/audit/events/" + event.eventId()).header("Authorization", tokenB))
                .andExpect(status().isNotFound());
        String listB = mvc.perform(get("/api/v1/audit/events?size=200").header("Authorization", tokenB))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(listB).doesNotContain(event.eventId().toString()).doesNotContain("Alice A");
    }

    private static String[] concat(String[] a, String[] b) {
        String[] all = new String[a.length + b.length];
        System.arraycopy(a, 0, all, 0, a.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }
}
