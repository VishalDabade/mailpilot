package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.AccessClaims;
import com.mailpilot.identity.access.application.AccessResolver;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** Platform events keep identity's tenant facts current (dispatcher called directly: no broker in tests). */
@SpringBootTest
@ActiveProfiles("test")
class PlatformEventsIntegrationTest {

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    AccessResolver access;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    private EventEnvelope event(String type, UUID tenant, Map<String, Object> payload) {
        return new EventEnvelope(
                UuidV7.next(),
                type,
                1,
                Instant.now(),
                "Tenant",
                tenant,
                tenant,
                null,
                null,
                null,
                json.valueToTree(payload));
    }

    private UUID newTenantUser(UUID tenant) {
        // Sign-up creates the user before platform-service provisions; a low-privilege role stands in here.
        UserAccount user = provisioning
                .createTenantUser(
                        tenant,
                        "signup-" + UUID.randomUUID() + "@test.local",
                        "New owner",
                        "Signup#Test2026",
                        SystemRoles.VIEWER,
                        null)
                .orElseThrow();
        return user.getId();
    }

    @Test
    void tenantProvisionedRecordsTenantWorkspaceAndOwnerOnce() {
        UUID tenant = UuidV7.next();
        UUID workspace = UuidV7.next();
        UUID owner = newTenantUser(tenant);
        Map<String, Object> payload = new HashMap<>();
        payload.put("tenantId", tenant.toString());
        payload.put("code", "acme-abc123");
        payload.put("status", "TRIAL");
        payload.put("ownerUserId", owner.toString());
        payload.put("defaultWorkspaceId", workspace.toString());

        assertThat(dispatcher.dispatch(event("TenantProvisioned", tenant, payload)))
                .isEqualTo(1);
        assertThat(dispatcher.dispatch(event("TenantProvisioned", tenant, payload)))
                .isEqualTo(1);

        AccessClaims claims = access.resolve(tenant, owner);
        assertThat(claims.roles()).contains(SystemRoles.TENANT_OWNER);
        assertThat(claims.workspaces()).containsExactly(workspace);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM role_assignment ra JOIN role r ON r.id = ra.role_id "
                                + "WHERE ra.tenant_id = ? AND ra.user_id = ? AND r.code = 'TENANT_OWNER'")
                        .params(UuidBytes.toBytes(tenant), UuidBytes.toBytes(owner))
                        .query(Long.class)
                        .single())
                .as("owner granted once")
                .isEqualTo(1L);
        assertThat(jdbc.sql("SELECT status FROM tenant_state WHERE tenant_id = ?")
                        .param(UuidBytes.toBytes(tenant))
                        .query(String.class)
                        .single())
                .isEqualTo("TRIAL");
    }

    @Test
    void ownerOfAnotherTenantIsNeverGranted() {
        UUID tenant = UuidV7.next();
        UUID stranger = newTenantUser(UuidV7.next());
        Map<String, Object> payload = Map.of("code", "x-000000", "status", "TRIAL", "ownerUserId", stranger.toString());

        dispatcher.dispatch(event("TenantProvisioned", tenant, payload));

        assertThat(jdbc.sql("SELECT COUNT(*) FROM role_assignment WHERE tenant_id = ? AND user_id = ?")
                        .params(UuidBytes.toBytes(tenant), UuidBytes.toBytes(stranger))
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void workspaceChangesUpdateTheWsClaimButNeverAnotherTenantsRow() {
        UUID tenant = UuidV7.next();
        UUID user = newTenantUser(tenant);
        UUID ws = UuidV7.next();

        dispatcher.dispatch(
                event("WorkspaceChanged", tenant, Map.of("workspaceId", ws.toString(), "status", "ACTIVE")));
        assertThat(access.resolve(tenant, user).workspaces()).containsExactly(ws);

        UUID attacker = UuidV7.next();
        dispatcher.dispatch(
                event("WorkspaceChanged", attacker, Map.of("workspaceId", ws.toString(), "status", "DELETED")));
        assertThat(access.resolve(tenant, user).workspaces())
                .as("other tenant cannot touch it")
                .containsExactly(ws);

        dispatcher.dispatch(
                event("WorkspaceChanged", tenant, Map.of("workspaceId", ws.toString(), "status", "DELETED")));
        assertThat(access.resolve(tenant, user).workspaces()).isEmpty();
    }
}
