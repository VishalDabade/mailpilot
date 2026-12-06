package com.mailpilot.common.tenant;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code mailpilot.tenant.guard.*}.
 *
 * @param enabled     SQL tenant guard on (default); turn off only in tooling, never in a service
 * @param extraTables tenant-owned tables without a JPA entity (reached only through hand-written SQL)
 */
@ConfigurationProperties("mailpilot.tenant.guard")
public record TenantGuardProperties(Boolean enabled, List<String> extraTables) {

    public TenantGuardProperties {
        enabled = enabled == null || enabled;
        extraTables = extraTables == null ? List.of() : List.copyOf(extraTables);
    }
}
