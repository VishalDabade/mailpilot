package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** The browser's authorization code + PKCE sign-in, step by step. */
final class SignInFlow {

    static final String CLIENT = "mailpilot-web";
    static final String CALLBACK = "http://localhost:5174/auth/callback";

    /** {@code status}: the token endpoint's, or 401 when the login form refused the password. */
    record Result(int status, JsonNode body, String afterLogin) {}

    private final MockMvc mvc;
    private final ObjectMapper json;

    SignInFlow(MockMvc mvc, ObjectMapper json) {
        this.mvc = mvc;
        this.json = json;
    }

    Result signIn(String email, String password) throws Exception {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        String verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        String challenge = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        MockHttpSession session = new MockHttpSession();

        URI authorize = URI.create("http://localhost/oauth2/authorize?response_type=code&client_id=" + CLIENT
                + "&redirect_uri=" + enc(CALLBACK) + "&scope=openid%20profile&state=st-1"
                + "&code_challenge=" + challenge + "&code_challenge_method=S256");
        MvcResult toLogin = mvc.perform(get(authorize).session(session).accept(MediaType.TEXT_HTML))
                .andReturn();
        assertThat(toLogin.getResponse().getRedirectedUrl()).endsWith("/login");

        MvcResult login = mvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("username", email)
                        .param("password", password))
                .andReturn();
        String afterLogin = login.getResponse().getRedirectedUrl();
        if (afterLogin == null || afterLogin.contains("/login?error")) {
            return new Result(401, null, afterLogin);
        }

        MvcResult code = mvc.perform(
                        get(URI.create(afterLogin)).session(session).accept(MediaType.TEXT_HTML))
                .andReturn();
        URI redirect = URI.create(code.getResponse().getRedirectedUrl());
        assertThat(redirect.toString()).startsWith(CALLBACK).contains("state=st-1");
        String authCode = Arrays.stream(redirect.getQuery().split("&"))
                .filter(p -> p.startsWith("code="))
                .map(p -> URLDecoder.decode(p.substring(5), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow();

        MvcResult token = mvc.perform(post("/oauth2/token")
                        .param("grant_type", "authorization_code")
                        .param("code", authCode)
                        .param("redirect_uri", CALLBACK)
                        .param("client_id", CLIENT)
                        .param("code_verifier", verifier))
                .andReturn();
        return new Result(
                token.getResponse().getStatus(),
                json.readTree(token.getResponse().getContentAsString()),
                afterLogin);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
