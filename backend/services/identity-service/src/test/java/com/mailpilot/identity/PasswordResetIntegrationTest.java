package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.mailpilot.identity.account.domain.RoleTemplates;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

/** Forgot password: a one-hour, one-time link; the new password ends every session. */
class PasswordResetIntegrationTest extends IdentityIntegrationTest {

    private MvcResult ask(String email) throws Exception {
        return mvc.perform(post("/forgot-password").param("email", email).with(csrf()))
                .andReturn();
    }

    private String sentToken(String email) {
        ArgumentCaptor<URI> link = ArgumentCaptor.forClass(URI.class);
        verify(mail).passwordReset(eq(email), anyString(), link.capture(), any(Instant.class));
        assertThat(link.getValue().toString()).startsWith("http://localhost:9081/reset-password?token=");
        return UriComponentsBuilder.fromUri(link.getValue())
                .build()
                .getQueryParams()
                .getFirst("token");
    }

    private MvcResult reset(String token, String password) throws Exception {
        return mvc.perform(post("/reset-password")
                        .param("token", token)
                        .param("password", password)
                        .param("confirmPassword", password)
                        .with(csrf()))
                .andReturn();
    }

    @Test
    void aResetLinkSetsANewPasswordAndEndsEverySession() throws Exception {
        String email = email("forgot");
        UUID id = createUser(email, RoleTemplates.VIEWER);
        signIn(browser(), email, PASSWORD);
        assertThat(sessionsOf(id)).isEqualTo(1);

        assertThat(ask(email).getResponse().getRedirectedUrl()).isEqualTo("/forgot-password?sent");
        String token = sentToken(email);
        assertThat(mvc.perform(get("/reset-password").param("token", token))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);

        String chosen = "copper meadow whistle";
        assertThat(reset(token, chosen).getResponse().getRedirectedUrl()).isEqualTo("/login?reset");

        assertThat(sessionsOf(id)).isZero();
        assertThat(submitLogin(browser(), email, PASSWORD).getResponse().getRedirectedUrl())
                .endsWith("/login?error");
        signIn(browser(), email, chosen);
        verify(mail).passwordChanged(eq(email), anyString(), any());
        assertThat(reset(token, "another fine password").getResponse().getStatus())
                .as("works once")
                .isEqualTo(410);
    }

    @Test
    void unknownAddressesGetTheSameAnswerAndNoEmail() throws Exception {
        assertThat(ask(email("nobody")).getResponse().getRedirectedUrl()).isEqualTo("/forgot-password?sent");
        verify(mail, never()).passwordReset(anyString(), anyString(), any(), any());
    }

    @Test
    void atMostOneLinkAMinute() throws Exception {
        String email = email("spam");
        createUser(email, RoleTemplates.VIEWER);

        ask(email);
        ask(email);

        verify(mail, times(1)).passwordReset(eq(email), anyString(), any(), any());
    }

    @Test
    void theNewPasswordFollowsThePolicy() throws Exception {
        String email = email("weak");
        createUser(email, RoleTemplates.VIEWER);
        ask(email);

        MvcResult weak = reset(sentToken(email), "password1234");

        assertThat(weak.getResponse().getStatus()).isEqualTo(422);
        assertThat(weak.getResponse().getContentAsString()).contains("too easy to guess");
    }
}
