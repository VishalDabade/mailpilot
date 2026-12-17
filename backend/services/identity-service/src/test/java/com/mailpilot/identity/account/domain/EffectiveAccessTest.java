package com.mailpilot.identity.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mailpilot.identity.account.domain.PermissionOverride.Effect;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EffectiveAccessTest {

    private static final UUID ADMIN = UUID.randomUUID();

    private static Role role(Map<String, String> grants) {
        return Role.custom("R" + UUID.randomUUID(), "Role", null, grants);
    }

    private static PermissionOverride grant(String scope) {
        return new PermissionOverride(Effect.GRANT, scope, ADMIN, Instant.EPOCH);
    }

    private static PermissionOverride deny() {
        return new PermissionOverride(Effect.DENY, null, ADMIN, Instant.EPOCH);
    }

    @Test
    void rolesAddUpAndAllBeatsOwn() {
        EffectiveAccess access = EffectiveAccess.of(
                List.of(
                        role(Map.of("audience.contact.view", Role.OWN, "campaign.campaign.view", Role.OWN)),
                        role(Map.of("audience.contact.view", Role.ALL))),
                Map.of(),
                Set.of());

        assertThat(access.grants())
                .containsExactly(
                        Map.entry("audience.contact.view", Role.ALL), Map.entry("campaign.campaign.view", Role.OWN));
        assertThat(access.permissionScopes()).containsExactly("campaign.campaign.view@OWN");
        assertThat(access.covers("campaign.campaign.view", Role.OWN)).isTrue();
        assertThat(access.covers("campaign.campaign.view", Role.ALL)).isFalse();
    }

    @Test
    void aDenyBeatsEveryRoleAndAGrantSetsTheScope() {
        EffectiveAccess access = EffectiveAccess.of(
                List.of(role(Map.of("audience.contact.delete", Role.ALL, "audience.contact.view", Role.ALL))),
                Map.of(
                        "audience.contact.delete", deny(),
                        "audience.contact.view", grant(Role.OWN),
                        "analytics.report.view", grant(Role.ALL)),
                Set.of());

        assertThat(access.grants())
                .containsExactly(
                        Map.entry("analytics.report.view", Role.ALL), Map.entry("audience.contact.view", Role.OWN));
    }

    @Test
    void inactivePermissionsAreHeldByNobody() {
        EffectiveAccess access = EffectiveAccess.of(
                List.of(role(Map.of("audience.contact.export", Role.ALL, "audience.contact.view", Role.ALL))),
                Map.of("analytics.report.export", grant(Role.ALL)),
                Set.of("audience.contact.export", "analytics.report.export"));

        assertThat(access.permissions()).containsExactly("audience.contact.view");
    }

    @Test
    void unchangedExceptionsKeepWhoGaveThem() {
        UserAccount user = UserAccount.invite("a@example.com", "A", List.of(role(Map.of())));
        user.replaceOverrides(Map.of("audience.contact.view", grant(Role.ALL)));
        PermissionOverride later = new PermissionOverride(Effect.GRANT, Role.ALL, UUID.randomUUID(), Instant.now());

        user.replaceOverrides(Map.of("audience.contact.view", later, "audience.contact.delete", deny()));

        assertThat(user.getOverrides().get("audience.contact.view").getGrantedBy())
                .isEqualTo(ADMIN);
        assertThat(user.getOverrides()).containsOnlyKeys("audience.contact.view", "audience.contact.delete");
    }

    @Test
    void defaultRolesCannotBeEditedAndAccessCannotBeSwitchedOff() {
        Role viewer = Role.system("VIEWER", "Viewer", null, Map.of());
        assertThatThrownBy(() -> viewer.edit("Mine", null, Map.of())).isInstanceOf(IllegalStateException.class);

        Permission permission =
                new Permission(PermissionCatalog.find("access.user.view").orElseThrow(), 1);
        assertThatThrownBy(() -> permission.changeStatus(Permission.Status.INACTIVE, ADMIN, Instant.now()))
                .isInstanceOf(IllegalStateException.class);
    }
}
