package com.mailpilot.hello;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import com.mailpilot.common.test.CrossTenantChecks;
import com.mailpilot.common.test.CrossTenantChecks.Endpoint;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Cross-tenant suite for hello-service (B-11 gate). The by-id probe is
 * {@code GreetingApiIntegrationTest.anotherTenantCannotSeeOrReadTheRecord}.
 */
@MailPilotIntegrationTest
@Tag("cross-tenant")
class CrossTenantSuiteTest {

    enum Isolation {
        /** No company data: health check and the caller's own token. */
        OPEN,
        COMPANY,
        BY_ID
    }

    private static final Map<String, Isolation> ENDPOINTS = Map.of(
            "GET /api/v1/hello/ping", Isolation.OPEN,
            "GET /api/v1/hello/me", Isolation.OPEN,
            "GET /api/v1/hello/greetings", Isolation.COMPANY,
            "POST /api/v1/hello/greetings", Isolation.COMPANY,
            "GET /api/v1/hello/greetings/{id}", Isolation.BY_ID);

    private static final Map<String, String> UNGUARDED =
            Map.of("outbox_event", "Event outbox: relayed for every company by the relay job; no API reads it.");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TenantTableRegistry guarded;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void everyEndpointIsListedAndCompanyOnesNeedAPermission() {
        List<Endpoint> all = CrossTenantChecks.endpoints(mappings);
        Set<String> actual = all.stream().map(Endpoint::key).collect(Collectors.toCollection(TreeSet::new));
        assertThat(actual).isEqualTo(new TreeSet<>(ENDPOINTS.keySet()));
        for (Endpoint e : all) {
            if (ENDPOINTS.get(e.key()) != Isolation.OPEN) {
                assertThat(e.permission()).as(e.key()).isNotNull();
                assertThat(e.staffOnly()).as(e.key()).isFalse();
            }
        }
    }

    @Test
    void everyTableWithATenantIsProtected() {
        assertThat(CrossTenantChecks.tableProtectionProblems(jdbc, guarded, UNGUARDED))
                .isEmpty();
    }

    @Test
    void staffAccountsCannotUseCompanyEndpoints() throws Exception {
        List<Endpoint> all = CrossTenantChecks.endpoints(mappings);
        String staff = TestJwt.platformUser()
                .perms(CrossTenantChecks.companyPermissions(all))
                .bearer();
        Map<String, Integer> wrong = new LinkedHashMap<>();
        for (Endpoint e : all) {
            if (ENDPOINTS.get(e.key()) != Isolation.OPEN) {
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
}
