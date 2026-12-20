package com.mailpilot.identity.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class RoleTemplatesTest {

    private static final Pattern CODE = Pattern.compile("^[a-z]+\\.[a-z_]+\\.[a-z_]+$");

    private static Map<String, String> grants(String role) {
        return RoleTemplates.ALL.stream()
                .collect(Collectors.toMap(RoleTemplates.Template::code, Function.identity()))
                .get(role)
                .permissions();
    }

    @Test
    void everyPermissionCodeIsModuleSubmoduleAction() {
        PermissionCatalog.ALL.forEach(p -> assertThat(p.code()).matches(CODE));
        assertThat(PermissionCatalog.ALL.stream()
                        .map(PermissionCatalog.Permission::code)
                        .distinct())
                .hasSameSizeAs(PermissionCatalog.ALL);
    }

    @Test
    void superAdminHoldsEverything() {
        assertThat(grants(RoleTemplates.SUPER_ADMIN)).hasSameSizeAs(PermissionCatalog.ALL);
    }

    @Test
    void adminHoldsEverythingButSystemAdministration() {
        assertThat(grants(RoleTemplates.ADMIN))
                .containsKeys("access.user.invite", "access.session.revoke", "audit.sign_in.view")
                .doesNotContainKey("system.monitoring.view");
    }

    /** User decision 2026-12-20: every person sees only their own records, Super Admin and Admin included. */
    @Test
    void noDefaultRoleSeesOtherPeoplesRecords() {
        for (RoleTemplates.Template t : RoleTemplates.ALL) {
            PermissionCatalog.ALL.stream()
                    .filter(PermissionCatalog.Permission::ownScope)
                    .filter(p -> t.permissions().containsKey(p.code()))
                    .forEach(p -> assertThat(t.permissions().get(p.code()))
                            .as("%s on %s", t.code(), p.code())
                            .isEqualTo(Role.OWN));
        }
        assertThat(grants(RoleTemplates.SUPER_ADMIN))
                .containsEntry("audience.contact.view", Role.OWN)
                .containsEntry("campaign.campaign.view", Role.OWN)
                .containsEntry("design.template.view", Role.OWN)
                // company setup has no OWN scope and stays shared
                .containsEntry("audience.tag.view", Role.ALL);
    }

    @Test
    void viewerSeesNothingOfAdministration() {
        assertThat(grants(RoleTemplates.VIEWER).keySet())
                .noneMatch(p -> p.startsWith("access.") || p.startsWith("audit.") || p.startsWith("system."));
    }

    @Test
    void defaultRolesFollowTheirTemplate() {
        Role role = Role.system("VIEWER", "Old name", null, Map.of("access.user.view", Role.ALL));

        boolean changed = role.followTemplate("Viewer", "Looks", Map.of());

        assertThat(changed).isTrue();
        assertThat(role.getName()).isEqualTo("Viewer");
        assertThat(role.getPermissions()).isEmpty();
        assertThat(role.followTemplate("Viewer", "Looks", Map.of())).isFalse();
    }
}
