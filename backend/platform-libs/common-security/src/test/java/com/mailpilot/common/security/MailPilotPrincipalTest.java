package com.mailpilot.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MailPilotPrincipalTest {

    private static MailPilotPrincipal principal(UserType type, Set<String> perms, Set<String> scoped) {
        return new MailPilotPrincipal(
                UUID.randomUUID(), type, UUID.randomUUID(), "Test", Set.of(), perms, scoped, Set.of());
    }

    @Test
    void grantsTenantWideAndScopedPermissions() {
        MailPilotPrincipal p = principal(UserType.TENANT, Set.of("contact.view"), Set.of("campaign.send@WS:abc"));
        assertThat(p.hasPermission("contact.view")).isTrue();
        assertThat(p.hasPermission("campaign.send")).isTrue();
        assertThat(p.hasPermission("campaign.approve")).isFalse();
    }

    @Test
    void scopedPrefixDoesNotLeakToLongerPermissionNames() {
        MailPilotPrincipal p = principal(UserType.TENANT, Set.of(), Set.of("campaign.sendx@WS:abc"));
        assertThat(p.hasPermission("campaign.send")).isFalse();
    }

    @Test
    void platformPermissionsCountOnlyForPlatformUsers() {
        assertThat(principal(UserType.TENANT, Set.of("platform.tenant.view"), Set.of())
                        .hasPermission("platform.tenant.view"))
                .isFalse();
        assertThat(principal(UserType.PLATFORM, Set.of("platform.tenant.view"), Set.of())
                        .hasPermission("platform.tenant.view"))
                .isTrue();
    }
}
