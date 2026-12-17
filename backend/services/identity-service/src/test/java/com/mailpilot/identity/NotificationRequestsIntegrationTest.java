package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.common.events.http.HttpEventForwarder;
import com.mailpilot.identity.account.application.AccountNotifications;
import com.mailpilot.identity.account.application.AccountService;
import com.mailpilot.identity.account.application.InvitationService;
import com.mailpilot.identity.account.domain.RoleTemplates;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;

/** What identity-service asks the notification centre in platform-service to tell people (F-06). */
class NotificationRequestsIntegrationTest extends IdentityIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AccountService accounts;

    @Autowired
    private InvitationService invitations;

    @Autowired
    private AccountNotifications notifications;

    /** The requests in the outbox that are addressed to this user. */
    private List<JsonNode> requestsFor(UUID userId) throws Exception {
        List<JsonNode> found = new ArrayList<>();
        for (String payload : jdbc.queryForList(
                "select payload::text from identity_outbox_event where event_type = 'notification.user.requested.v1'"
                        + " and payload::text like ? order by occurred_at, id",
                String.class,
                "%" + userId + "%")) {
            found.add(json.readTree(payload));
        }
        return found;
    }

    @Test
    void requestsArePushedToPlatformService() {
        EventHandler forwarder =
                context.getBeansOfType(HttpEventForwarder.class).get("httpEventForwarder-platform-audit");
        assertThat(forwarder.handles("notification.user.requested.v1")).isTrue();
    }

    @Test
    void aLockedAccountIsToldOnce() throws Exception {
        String email = email("locked");
        UUID user = createUser(email, RoleTemplates.VIEWER);

        accounts.recordFailedLogin(email, 1, Duration.ofMinutes(15));
        accounts.recordFailedLogin(email, 1, Duration.ofMinutes(15));

        List<JsonNode> sent = requestsFor(user);
        assertThat(sent).hasSize(1);
        JsonNode request = sent.getFirst();
        assertThat(request.path("kind").asText()).isEqualTo("security.account_locked");
        assertThat(request.path("recipients").path(0).path("email").asText()).isEqualTo(email);
        assertThat(request.path("params").path("until").asText()).endsWith("Z");
    }

    @Test
    void aChangedPasswordIsToldInTheApp() throws Exception {
        UUID user = createUser(email("password"), RoleTemplates.VIEWER);
        assertThat(context.getBeansOfType(EventHandler.class).values()).anySatisfy(h -> {
            assertThat(h.name()).isEqualTo("notify-password-changed");
            assertThat(h.handles(AccountService.PASSWORD_CHANGED_EVENT)).isTrue();
        });

        notifications.passwordChanged(user, "RESET");

        List<JsonNode> sent = requestsFor(user);
        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().path("kind").asText()).isEqualTo("security.password_changed");
        assertThat(sent.getFirst().path("params").path("how").asText()).isEqualTo("RESET");
        assertThat(sent.getFirst().path("link").asText()).isEqualTo("/profile");
    }

    @Test
    void theInviterHearsOnceWhenAnInvitationRanOut() throws Exception {
        UUID admin = createUser(email("inviter"), RoleTemplates.ADMIN);
        String invitee = email("late");
        String body = mvc.perform(post("/api/v1/identity/invitations")
                        .header(
                                "Authorization",
                                bearer(admin, List.of(RoleTemplates.ADMIN), "access.user.invite", "access.user.view"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email",
                                invitee,
                                "name",
                                "Late Person",
                                "roleIds",
                                List.of(roleId(RoleTemplates.VIEWER))))))
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID inviteeId = UUID.fromString(
                json.readTree(body).path("data").path("user").path("id").asText());
        jdbc.update("update user_invitation set expires_at = now() - interval '1 hour' where user_id = ?", inviteeId);

        assertThat(invitations.noticeExpired()).isPositive();
        assertThat(invitations.noticeExpired()).isZero();

        List<JsonNode> sent = requestsFor(admin);
        assertThat(sent).hasSize(1);
        JsonNode request = sent.getFirst();
        assertThat(request.path("kind").asText()).isEqualTo("team.invitation_expired");
        assertThat(request.path("params").path("email").asText()).isEqualTo(invitee);
        assertThat(request.path("link").asText()).isEqualTo("/team/users/" + inviteeId);
    }
}
