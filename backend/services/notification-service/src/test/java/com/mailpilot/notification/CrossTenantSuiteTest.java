package com.mailpilot.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import com.mailpilot.common.test.CrossTenantChecks;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Cross-tenant suite for notification-service (B-11 gate): no company API, tables accounted for. */
@MailPilotIntegrationTest
@Tag("cross-tenant")
class CrossTenantSuiteTest {

    private static final Map<String, String> UNGUARDED = Map.of(
            "outbox_event",
            "Event outbox: relayed for every company by the relay job; no API reads it.",
            "platform_email",
            "Delivery queue of MailPilot's own emails (verification, invitations, security notices), drained for"
                    + " every company by the sender job. No API reads it; tenant_id is kept for support and retention.");

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TenantTableRegistry guarded;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void hasNoCompanyApi() {
        assertThat(CrossTenantChecks.endpoints(mappings))
                .as("a new API needs its own cross-tenant checks")
                .isEmpty();
    }

    @Test
    void everyTableWithATenantIsAccountedFor() {
        assertThat(CrossTenantChecks.tableProtectionProblems(jdbc, guarded, UNGUARDED))
                .isEmpty();
    }
}
