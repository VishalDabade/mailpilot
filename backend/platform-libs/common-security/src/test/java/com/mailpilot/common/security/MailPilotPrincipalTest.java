package com.mailpilot.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MailPilotPrincipalTest {

    private static MailPilotPrincipal user(Set<String> perms, Map<String, Set<String>> scopes) {
        return new MailPilotPrincipal(UUID.randomUUID(), "Asha", "asha@example.com", Set.of(), perms, scopes);
    }

    @Test
    void permissionWithoutScopeCoversAllRecords() {
        MailPilotPrincipal p = user(Set.of("campaign.campaign.view"), Map.of());
        assertThat(p.scopesOf("campaign.campaign.view")).containsExactly("ALL");
        assertThat(p.ownRecordsOnly("campaign.campaign.view")).isFalse();
    }

    @Test
    void ownScopeLimitsToOwnRecords() {
        MailPilotPrincipal p = user(Set.of("campaign.campaign.view"), Map.of("campaign.campaign.view", Set.of("OWN")));
        assertThat(p.ownRecordsOnly("campaign.campaign.view")).isTrue();
    }

    @Test
    void allWinsOverOwn() {
        MailPilotPrincipal p =
                user(Set.of("campaign.campaign.view"), Map.of("campaign.campaign.view", Set.of("OWN", "ALL")));
        assertThat(p.ownRecordsOnly("campaign.campaign.view")).isFalse();
    }

    @Test
    void scopeWithoutThePermissionGivesNothing() {
        MailPilotPrincipal p = user(Set.of(), Map.of("campaign.campaign.view", Set.of("OWN")));
        assertThat(p.scopesOf("campaign.campaign.view")).isEmpty();
        assertThat(p.hasPermission("campaign.campaign.view")).isFalse();
    }

    @Test
    void systemPermissionsAreOrdinaryPermissions() {
        assertThat(user(Set.of("system.config.configure"), Map.of()).hasPermission("system.config.configure"))
                .isTrue();
    }
}
