package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.identity.account.domain.RoleTemplates;
import com.mailpilot.identity.account.domain.UserStatus;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

/** Invite only: an admin invites, the person chooses a password with the emailed link and is signed in. */
class InvitationIntegrationTest extends IdentityIntegrationTest {

    /** A real Admin: what one may give away is looked up from their account (F-03). */
    private UUID admin;

    @BeforeEach
    void anAdmin() {
        admin = createUser(email("admin"), RoleTemplates.ADMIN);
    }

    private String adminToken() {
        return bearer(admin, List.of(RoleTemplates.ADMIN), "access.user.invite", "access.user.view");
    }

    private MvcResult invite(String token, String email, String... roleCodes) throws Exception {
        List<UUID> roleIds =
                java.util.Arrays.stream(roleCodes).map(this::roleId).toList();
        return mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", email, "name", "Invited Person", "roleIds", roleIds))))
                .andReturn();
    }

    /** The token from the link of the latest invitation email. */
    private String sentToken(int times) {
        ArgumentCaptor<URI> link = ArgumentCaptor.forClass(URI.class);
        verify(mail, Mockito.times(times)).invitation(anyString(), anyString(), link.capture(), any(Instant.class));
        URI last = link.getAllValues().get(link.getAllValues().size() - 1);
        assertThat(last.toString()).startsWith("http://localhost:9081/invite?token=");
        return UriComponentsBuilder.fromUri(last).build().getQueryParams().getFirst("token");
    }

    private MvcResult accept(TestBrowser browser, String token, String password) throws Exception {
        return browser.perform(post("/invite")
                .param("token", token)
                .param("password", password)
                .param("confirmPassword", password)
                .with(csrf()));
    }

    @Test
    void anInvitedPersonSetsTheirPasswordAndIsSignedIn() throws Exception {
        String email = email("invitee");
        MvcResult created = invite(adminToken(), email, RoleTemplates.VIEWER);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        JsonNode invited =
                json.readTree(created.getResponse().getContentAsString()).path("data");
        JsonNode user = invited.path("user");
        assertThat(user.path("status").asText()).isEqualTo("INVITED");
        UUID id = UUID.fromString(user.path("id").asText());

        String token = sentToken(1);
        assertThat(invited.path("invitationLink").asText())
                .as("the admin can copy the emailed link")
                .isEqualTo("http://localhost:9081/invite?token=" + token);
        MvcResult page = mvc.perform(get("/invite").param("token", token)).andReturn();
        assertThat(page.getResponse().getContentAsString()).contains(email);
        assertThat(page.getResponse().getHeader("Referrer-Policy")).isEqualTo("no-referrer");

        TestBrowser browser = browser();
        assertThat(accept(browser, token, "short").getResponse().getStatus()).isEqualTo(422);
        MvcResult accepted = accept(browser, token, PASSWORD);

        assertThat(accepted.getResponse().getRedirectedUrl()).isEqualTo("http://localhost:5173/?welcome=1");
        assertThat(users.findById(id).orElseThrow().getStatus()).isEqualTo(UserStatus.ACTIVE);
        Pkce pkce = new Pkce();
        assertThat(codeOf(renew(browser, pkce)))
                .as("signed in without typing the password again")
                .isNotNull();
        assertThat(outcomes(id)).containsExactly("SUCCESS");
        assertThat(jdbc.queryForList(
                        "select payload::text from identity_outbox_event"
                                + " where subject = 'notification/team.invitation_accepted' and payload::text like ?",
                        String.class,
                        "%" + id + "%"))
                .as("the inviter is told")
                .singleElement()
                .asString()
                .contains(admin.toString(), email);

        assertThat(accept(browser(), token, "another long password")
                        .getResponse()
                        .getStatus())
                .as("a link works once")
                .isEqualTo(410);
    }

    @Test
    void aResentInvitationReplacesTheOldLink() throws Exception {
        String email = email("resend");
        UUID id = UUID.fromString(json.readTree(invite(adminToken(), email, RoleTemplates.VIEWER)
                        .getResponse()
                        .getContentAsString())
                .path("data")
                .path("user")
                .path("id")
                .asText());
        String first = sentToken(1);

        MvcResult resent = mvc.perform(
                        post("/api/v1/identity/invitations/{id}/resend", id).header("Authorization", adminToken()))
                .andReturn();

        assertThat(resent.getResponse().getStatus()).isEqualTo(200);
        String second = sentToken(2);
        assertThat(mvc.perform(get("/invite").param("token", first))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(410);
        assertThat(accept(browser(), second, PASSWORD).getResponse().getStatus())
                .isEqualTo(302);
    }

    @Test
    void aCopiedLinkIsNotEmailedAndReplacesTheOldLink() throws Exception {
        String email = email("copy");
        UUID id = UUID.fromString(json.readTree(invite(adminToken(), email, RoleTemplates.VIEWER)
                        .getResponse()
                        .getContentAsString())
                .path("data")
                .path("user")
                .path("id")
                .asText());
        String emailed = sentToken(1);

        MvcResult copied = mvc.perform(
                        post("/api/v1/identity/invitations/{id}/link", id).header("Authorization", adminToken()))
                .andReturn();

        assertThat(copied.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json.readTree(copied.getResponse().getContentAsString()).path("data");
        String link = data.path("invitationLink").asText();
        assertThat(link).startsWith("http://localhost:9081/invite?token=");
        assertThat(data.path("linkExpiresAt").asText()).isNotBlank();
        sentToken(1); // nothing more was emailed
        String token = UriComponentsBuilder.fromUriString(link)
                .build()
                .getQueryParams()
                .getFirst("token");
        assertThat(token).isNotEqualTo(emailed);
        assertThat(mvc.perform(get("/invite").param("token", emailed))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .as("the emailed link stopped working")
                .isEqualTo(410);
        assertThat(accept(browser(), token, PASSWORD).getResponse().getStatus())
                .as("the copied link works")
                .isEqualTo(302);
        assertThat(mvc.perform(post("/api/v1/identity/invitations/{id}/link", id)
                                .header("Authorization", adminToken()))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .as("no link once the invitation was accepted")
                .isEqualTo(409);
    }

    @Test
    void aCancelledInvitationStopsTheLinkAndFreesTheAddress() throws Exception {
        String email = email("cancel");
        UUID id = UUID.fromString(json.readTree(invite(adminToken(), email, RoleTemplates.VIEWER)
                        .getResponse()
                        .getContentAsString())
                .path("data")
                .path("user")
                .path("id")
                .asText());
        String token = sentToken(1);

        MvcResult cancelled = mvc.perform(
                        delete("/api/v1/identity/invitations/{id}", id).header("Authorization", adminToken()))
                .andReturn();

        assertThat(cancelled.getResponse().getStatus()).isEqualTo(204);
        assertThat(mvc.perform(get("/invite").param("token", token))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(410);
        assertThat(users.findById(id)).as("gone from the user list").isEmpty();
        assertThat(invite(adminToken(), email, RoleTemplates.VIEWER)
                        .getResponse()
                        .getStatus())
                .as("the address can be invited again")
                .isEqualTo(201);
    }

    @Test
    void anAddressHasOneAccount() throws Exception {
        String email = email("twice");
        createUser(email, RoleTemplates.VIEWER);

        MvcResult again = invite(adminToken(), email.toUpperCase(), RoleTemplates.VIEWER);

        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(again.getResponse().getContentAsString()).contains("EMAIL_TAKEN");
        verify(mail, never()).invitation(anyString(), anyString(), any(), any());
    }

    @Test
    void onlyASuperAdminCanInviteASuperAdmin() throws Exception {
        MvcResult byAdmin = invite(adminToken(), email("boss"), RoleTemplates.SUPER_ADMIN);
        assertThat(byAdmin.getResponse().getStatus()).isEqualTo(422);
        assertThat(byAdmin.getResponse().getContentAsString()).contains("SUPER_ADMIN_ONLY");

        String superAdmin = bearer(admin, List.of(RoleTemplates.SUPER_ADMIN), "access.user.invite");
        assertThat(invite(superAdmin, email("boss"), RoleTemplates.SUPER_ADMIN)
                        .getResponse()
                        .getStatus())
                .isEqualTo(201);
    }

    @Test
    void invitingNeedsThePermissionAndValidInput() throws Exception {
        String viewer = bearer(admin, "access.user.view");
        assertThat(invite(viewer, email("x"), RoleTemplates.VIEWER)
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);

        MvcResult noRole = mvc.perform(post("/api/v1/identity/invitations")
                        .header("Authorization", adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", "not-an-email", "name", "X", "roleIds", List.of()))))
                .andReturn();
        assertThat(noRole.getResponse().getStatus()).isEqualTo(400);
        assertThat(noRole.getResponse().getContentAsString()).contains("VALIDATION_FAILED");
    }

    @Test
    void aBrokenOrUnknownLinkReadsLikeAnExpiredOne() throws Exception {
        assertThat(mvc.perform(get("/invite").param("token", "x".repeat(43)))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(410);
        assertThat(mvc.perform(get("/invite")).andReturn().getResponse().getStatus())
                .isEqualTo(410);
        verify(mail, never()).invitation(anyString(), eq("never"), any(), any());
    }
}
