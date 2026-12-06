package com.mailpilot.identity.tenancy.application;

import com.mailpilot.common.web.UuidBytes;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Whether people of a company may sign in, from {@code tenant_state} (copied from platform-service
 * events). Suspended and closed companies cannot sign in or renew tokens. A company identity has not
 * heard about yet (provisioning in flight) is allowed.
 */
@Service
public class TenantSignInPolicy {

    static final Set<String> BLOCKED = Set.of("SUSPENDED", "CLOSED");

    private final JdbcClient jdbc;

    public TenantSignInPolicy(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean allowsSignIn(UUID tenantId) {
        if (tenantId == null) {
            return true; // platform users
        }
        return jdbc.sql("SELECT status FROM tenant_state WHERE tenant_id = ?")
                .param(UuidBytes.toBytes(tenantId))
                .query(String.class)
                .optional()
                .map(status -> !BLOCKED.contains(status))
                .orElse(true);
    }
}
