package com.mailpilot.identity.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AccountRulesTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

    private static Role role(String code, Map<String, String> permissions) {
        return Role.system(code, code, null, permissions);
    }

    private static UserAccount active() {
        UserAccount user = UserAccount.invite("A@Example.com ", "Alice", List.of(role("VIEWER", Map.of())));
        user.activateWithPassword("{bcrypt}x", NOW);
        return user;
    }

    @Test
    void emailIsStoredInLowerCase() {
        assertThat(active().getEmail()).isEqualTo("a@example.com");
    }

    @Test
    void aUserNeedsAtLeastOneRole() {
        assertThatThrownBy(() -> UserAccount.invite("a@example.com", "A", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invitedUsersCannotSignInUntilTheyChooseAPassword() {
        UserAccount user = UserAccount.invite("a@example.com", "A", List.of(role("VIEWER", Map.of())));
        assertThat(user.canLogIn()).isFalse();

        user.activateWithPassword("{bcrypt}x", NOW);

        assertThat(user.canLogIn()).isTrue();
        assertThat(user.getPasswordChangedAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> user.activateWithPassword("{bcrypt}y", NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void locksAfterFiveWrongPasswordsForFifteenMinutes() {
        UserAccount user = active();
        for (int i = 0; i < 4; i++) {
            user.recordFailedLogin(5, Duration.ofMinutes(15), NOW);
        }
        assertThat(user.isLocked(NOW)).isFalse();

        user.recordFailedLogin(5, Duration.ofMinutes(15), NOW);

        assertThat(user.isLocked(NOW)).isTrue();
        assertThat(user.isLocked(NOW.plus(Duration.ofMinutes(16)))).isFalse();
    }

    @Test
    void attemptsDuringALockDoNotExtendIt() {
        UserAccount user = active();
        for (int i = 0; i < 5; i++) {
            user.recordFailedLogin(5, Duration.ofMinutes(15), NOW);
        }
        Instant lockedUntil = user.getLockedUntil();

        user.recordFailedLogin(5, Duration.ofMinutes(15), NOW.plus(Duration.ofMinutes(10)));

        assertThat(user.getLockedUntil()).isEqualTo(lockedUntil);
    }

    @Test
    void theFirstAdminMustChangeThePasswordAndChangingItEndsTheRequirement() {
        UserAccount admin =
                UserAccount.firstAdmin("root@example.com", "Root", "{bcrypt}x", role("SUPER_ADMIN", Map.of()));
        assertThat(admin.canLogIn()).isTrue();
        assertThat(admin.isMustChangePassword()).isTrue();

        admin.changePassword("{bcrypt}y", NOW);

        assertThat(admin.isMustChangePassword()).isFalse();
    }

    @Test
    void aChangedPasswordEndsALockout() {
        UserAccount user = active();
        for (int i = 0; i < 5; i++) {
            user.recordFailedLogin(5, Duration.ofMinutes(15), NOW);
        }

        user.changePassword("{bcrypt}y", NOW);

        assertThat(user.isLocked(NOW)).isFalse();
    }

    @Test
    void deactivatedUsersCannotSignInAndReactivationRestoresTheirStatus() {
        UserAccount user = active();
        user.deactivate();
        assertThat(user.canLogIn()).isFalse();
        assertThatThrownBy(user::deactivate).isInstanceOf(IllegalStateException.class);

        user.reactivate();

        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);

        UserAccount invited = UserAccount.invite("b@example.com", "B", List.of(role("VIEWER", Map.of())));
        invited.deactivate();
        invited.reactivate();
        assertThat(invited.getStatus()).as("still needs the invitation").isEqualTo(UserStatus.INVITED);
    }

    @Test
    void permissionsAreTheUnionOfTheRolesAndOwnScopeOnlyWhenNoRoleGivesAll() {
        UserAccount user = UserAccount.invite(
                "a@example.com",
                "A",
                List.of(
                        role("A", Map.of("campaign.campaign.view", Role.OWN, "campaign.campaign.update", Role.OWN)),
                        role("B", Map.of("campaign.campaign.view", Role.ALL, "audience.contact.view", Role.ALL))));

        assertThat(user.access(Set.of()).permissions())
                .containsExactly("audience.contact.view", "campaign.campaign.update", "campaign.campaign.view");
        assertThat(user.access(Set.of()).permissionScopes()).containsExactly("campaign.campaign.update@OWN");
    }
}
