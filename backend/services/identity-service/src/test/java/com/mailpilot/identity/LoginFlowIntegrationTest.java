package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.identity.account.domain.RoleTemplates;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

/** The real browser sign-in: authorization code + PKCE, sessions in PostgreSQL, end to end. */
class LoginFlowIntegrationTest extends IdentityIntegrationTest {

    @Test
    void signInIssuesTokensWithTheUsersClaims() throws Exception {
        String email = email("claims");
        UUID id = createUser(email, RoleTemplates.ADMIN);

        Tokens tokens = signIn(browser(), email.toUpperCase(), PASSWORD);

        JsonNode c = tokens.accessClaims();
        assertThat(c.path("sub").asText()).isEqualTo(id.toString());
        assertThat(c.path("iss").asText()).isEqualTo(ISSUER);
        assertThat(c.path("email").asText()).isEqualTo(email);
        assertThat(c.path("roles").toString()).contains(RoleTemplates.ADMIN);
        assertThat(c.path("perms").toString()).contains("access.user.invite").doesNotContain("system.monitoring.view");
        assertThat(c.path("exp").asLong() - c.path("iat").asLong()).isEqualTo(900);
        assertThat(claims(tokens.idToken()).path("email").asText()).isEqualTo(email);
        assertThat(outcomes(id)).containsExactly("SUCCESS");
        assertThat(sessionsOf(id)).isEqualTo(1);
    }

    @Test
    void theTokenOpensTheApis() throws Exception {
        String email = email("api");
        createUser(email, RoleTemplates.SUPER_ADMIN);
        Tokens tokens = signIn(browser(), email, PASSWORD);

        MvcResult me = mvc.perform(get("/api/v1/identity/me").header("Authorization", "Bearer " + tokens.accessToken()))
                .andReturn();
        assertThat(me.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(me.getResponse().getContentAsString())
                        .path("data")
                        .path("email")
                        .asText())
                .isEqualTo(email);

        MvcResult ping = mvc.perform(
                        get("/api/v1/identity/ping").header("Authorization", "Bearer " + tokens.accessToken()))
                .andReturn();
        assertThat(ping.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unknownEmailAndWrongPasswordAnswerTheSame() throws Exception {
        String email = email("wrong");
        UUID id = createUser(email, RoleTemplates.VIEWER);

        String unknown =
                submitLogin(browser(), email("nobody"), PASSWORD).getResponse().getRedirectedUrl();
        String wrong =
                submitLogin(browser(), email, "not the password").getResponse().getRedirectedUrl();

        assertThat(unknown).isEqualTo(wrong).endsWith("/login?error");
        assertThat(outcomes(id)).containsExactly("WRONG_PASSWORD");
    }

    @Test
    void fiveWrongPasswordsLockTheAccountAndAnAdminCanUnlockIt() throws Exception {
        String email = email("lock");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        for (int i = 0; i < 5; i++) {
            submitLogin(browser(), email, "not the password " + i);
        }

        MvcResult locked = submitLogin(browser(), email, PASSWORD);

        assertThat(locked.getResponse().getRedirectedUrl()).endsWith("/login?error");
        assertThat(outcomes(id)).endsWith("LOCKED");

        UUID admin = UUID.randomUUID();
        mvc.perform(post("/api/v1/identity/users/{id}/unlock", id)
                        .header("Authorization", bearer(admin, "access.user.update")))
                .andReturn();
        assertThat(submitLogin(browser(), email, PASSWORD).getResponse().getRedirectedUrl())
                .doesNotContain("error");
    }

    @Test
    void aDeactivatedUserCannotSignInNorRenewTheirToken() throws Exception {
        String email = email("gone");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        TestBrowser browser = browser();
        signIn(browser, email, PASSWORD);

        MvcResult deactivated = mvc.perform(post("/api/v1/identity/users/{id}/deactivate", id)
                        .header("Authorization", bearer(UUID.randomUUID(), "access.user.deactivate")))
                .andReturn();
        assertThat(deactivated.getResponse().getStatus()).isEqualTo(200);

        assertThat(sessionsOf(id)).as("sessions end with the deactivation").isZero();
        Pkce pkce = new Pkce();
        assertThat(renew(browser, pkce).getResponse().getRedirectedUrl())
                .as("no session any more: the silent renewal fails")
                .contains("error=login_required");
        assertThat(submitLogin(browser(), email, PASSWORD).getResponse().getRedirectedUrl())
                .endsWith("/login?error");
        assertThat(outcomes(id)).endsWith("DISABLED");
    }

    @Test
    void aUserDeactivatedWhileTheSessionStaysGetsNoNewToken() throws Exception {
        String email = email("stale");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        TestBrowser browser = browser();
        signIn(browser, email, PASSWORD);
        Pkce pkce = new Pkce();
        String code = codeOf(renew(browser, pkce));
        // deactivated directly, so the session survives: the token endpoint must still refuse
        tx.executeWithoutResult(s -> users.findById(id).orElseThrow().deactivate());

        MvcResult token = exchange(code, pkce);

        assertThat(token.getResponse().getStatus()).isEqualTo(400);
        assertThat(token.getResponse().getContentAsString()).contains("access_denied");
    }

    @Test
    void silentRenewalIssuesAFreshToken() throws Exception {
        String email = email("renew");
        createUser(email, RoleTemplates.VIEWER);
        TestBrowser browser = browser();
        signIn(browser, email, PASSWORD);

        Pkce pkce = new Pkce();
        String code = codeOf(renew(browser, pkce));

        assertThat(code).isNotNull();
        assertThat(exchange(code, pkce).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void signOutEndsTheSessionAndIsRecorded() throws Exception {
        String email = email("out");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        TestBrowser browser = browser();
        Tokens tokens = signIn(browser, email, PASSWORD);

        // in the query string, as the browser sends it (the endpoint reads GET parameters from there)
        URI logout = UriComponentsBuilder.fromPath("/connect/logout")
                .queryParam("id_token_hint", tokens.idToken())
                .queryParam("client_id", CLIENT)
                .queryParam("post_logout_redirect_uri", AFTER_LOGOUT)
                .encode()
                .build()
                .toUri();
        MvcResult out = browser.perform(get(logout));

        assertThat(out.getResponse().getRedirectedUrl())
                .as(out.getResponse().getStatus() + " " + out.getResponse().getContentAsString())
                .startsWith(AFTER_LOGOUT);
        assertThat(sessionsOf(id)).isZero();
        assertThat(outcomes(id)).containsExactly("SUCCESS", "SIGN_OUT");
    }

    @Test
    void theFirstSuperAdminMustChooseTheirOwnPasswordBeforeUsingMailPilot() throws Exception {
        UUID root = users.findByEmail(ROOT_EMAIL).orElseThrow().getId();
        TestBrowser browser = browser();
        Pkce pkce = new Pkce();
        browser.perform(get(authorize(pkce, false)).accept(MediaType.TEXT_HTML));

        MvcResult login = submitLogin(browser, ROOT_EMAIL, ROOT_PASSWORD);
        assertThat(login.getResponse().getRedirectedUrl()).endsWith("/account/password");
        MvcResult page = browser.perform(get("/account/password"));
        assertThat(page.getResponse().getContentAsString()).contains("Choose your own password");

        MvcResult sameAgain = browser.perform(post("/account/password")
                .param("currentPassword", ROOT_PASSWORD)
                .param("password", ROOT_PASSWORD)
                .param("confirmPassword", ROOT_PASSWORD)
                .with(csrf()));
        assertThat(sameAgain.getResponse().getStatus()).isEqualTo(422);

        String chosen = "violet harbour lantern";
        MvcResult changed = browser.perform(post("/account/password")
                .param("currentPassword", ROOT_PASSWORD)
                .param("password", chosen)
                .param("confirmPassword", chosen)
                .with(csrf()));
        String back = changed.getResponse().getRedirectedUrl();
        assertThat(back).as("the app's sign-in continues").contains("/oauth2/authorize");

        Tokens tokens = codeToTokens(browser, URI.create(back), pkce);
        assertThat(tokens.accessClaims().path("perms").toString()).contains("system.monitoring.view");
        assertThat(users.findById(root).orElseThrow().isMustChangePassword()).isFalse();
        verify(mail).passwordChanged(eq(ROOT_EMAIL), eq("Root Admin"), any());
    }

    @Test
    void changingThePasswordEndsTheOtherSessionsOnly() throws Exception {
        String email = email("change");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        TestBrowser here = browser();
        TestBrowser elsewhere = browser();
        signIn(here, email, PASSWORD);
        signIn(elsewhere, email, PASSWORD);
        assertThat(sessionsOf(id)).isEqualTo(2);

        MvcResult wrong = here.perform(post("/account/password")
                .param("currentPassword", "not it at all")
                .param("password", "violet harbour lantern")
                .param("confirmPassword", "violet harbour lantern")
                .with(csrf()));
        assertThat(wrong.getResponse().getStatus()).isEqualTo(422);
        assertThat(wrong.getResponse().getContentAsString()).contains("current password is not correct");

        MvcResult ok = here.perform(post("/account/password")
                .param("currentPassword", PASSWORD)
                .param("password", "violet harbour lantern")
                .param("confirmPassword", "violet harbour lantern")
                .with(csrf()));

        assertThat(ok.getResponse().getRedirectedUrl()).endsWith("/account/password?changed");
        assertThat(sessionsOf(id)).isEqualTo(1);
        assertThat(codeOf(renew(here, new Pkce()))).as("still signed in here").isNotNull();
        assertThat(renew(elsewhere, new Pkce()).getResponse().getRedirectedUrl())
                .contains("error=login_required");
    }

    @Test
    void changePasswordNeedsASignIn() throws Exception {
        assertThat(mvc.perform(get("/account/password"))
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl())
                .endsWith("/login");
    }

    @Test
    void peopleSeeAndEndTheirOwnSessions() throws Exception {
        String email = email("sessions");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        TestBrowser laptop = browser();
        Tokens tokens = signIn(laptop, email, PASSWORD);
        signIn(browser(), email, PASSWORD);
        String auth = "Bearer " + tokens.accessToken();

        JsonNode list = json.readTree(
                        mvc.perform(get("/api/v1/identity/me/sessions").header("Authorization", auth))
                                .andReturn()
                                .getResponse()
                                .getContentAsString())
                .path("data");
        assertThat(list).hasSize(2);
        assertThat(list.get(0).path("ip").asText()).isEqualTo("127.0.0.1");
        assertThat(list.get(0).path("id").asText()).hasSize(43);

        for (JsonNode s : list) {
            MvcResult ended = mvc.perform(delete(
                                    "/api/v1/identity/me/sessions/{id}",
                                    s.path("id").asText())
                            .header("Authorization", auth))
                    .andReturn();
            assertThat(ended.getResponse().getStatus()).isEqualTo(204);
        }
        assertThat(sessionsOf(id)).isZero();
        assertThat(mvc.perform(delete("/api/v1/identity/me/sessions/{id}", "nope")
                                .header("Authorization", auth))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(404);
    }
}
