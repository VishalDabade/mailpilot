package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.identity.mfa.application.Totp;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The browser's authorization code + PKCE sign-in, including the second step: a code when two-step
 * sign-in is on, or the required setup (secret read from the page, recovery codes returned).
 */
final class SignInFlow {

    /** {@code status}: the token endpoint's, or 401 for a rejected password/code. */
    record Result(
            int status,
            JsonNode body,
            String afterLogin,
            String setupSecret,
            List<String> recoveryCodes,
            MockHttpSession session) {}

    private static final Pattern SECRET = Pattern.compile("class=\"secret\">([A-Z2-7 ]+)<");
    private static final Pattern CODE = Pattern.compile("<li>([a-z0-9]{5}-[a-z0-9]{5})</li>");
    private static final Pattern CONTINUE = Pattern.compile("class=\"button\" href=\"([^\"]+)\"");

    private final MockMvc mvc;
    private final ObjectMapper json;

    SignInFlow(MockMvc mvc, ObjectMapper json) {
        this.mvc = mvc;
        this.json = json;
    }

    static String currentCode(String secret, int stepsAhead) {
        return Totp.code(secret, Totp.step(Instant.now()) + stepsAhead);
    }

    Result signIn(String client, String callback, String email, String password, Supplier<String> mfaCode)
            throws Exception {
        byte[] random = new byte[32];
        new java.security.SecureRandom().nextBytes(random);
        String verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        String challenge = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        MockHttpSession session = new MockHttpSession();

        URI authorize = URI.create("http://localhost/oauth2/authorize?response_type=code&client_id=" + client
                + "&redirect_uri=" + enc(callback) + "&scope=openid%20profile&state=st-1"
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
        String secret = null;
        List<String> codes = List.of();
        if (afterLogin == null || afterLogin.contains("/login?error")) {
            return new Result(401, null, afterLogin, null, codes, session);
        }
        if (afterLogin.endsWith("/login/mfa")) {
            MvcResult step = mvc.perform(
                            post("/login/mfa").session(session).with(csrf()).param("code", mfaCode.get()))
                    .andReturn();
            afterLogin = step.getResponse().getRedirectedUrl();
            if (afterLogin == null || afterLogin.contains("/login?error")) {
                return new Result(401, null, "/login/mfa", null, codes, session);
            }
        } else if (afterLogin.endsWith("/login/mfa/setup")) {
            String page = mvc.perform(get("/login/mfa/setup").session(session))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();
            Matcher m = SECRET.matcher(page);
            assertThat(m.find()).as("secret shown on the setup page").isTrue();
            secret = m.group(1).replace(" ", "");
            String done = mvc.perform(post("/login/mfa/setup")
                            .session(session)
                            .with(csrf())
                            .param("code", currentCode(secret, 0)))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();
            codes = new ArrayList<>();
            Matcher c = CODE.matcher(done);
            while (c.find()) {
                codes.add(c.group(1));
            }
            Matcher next = CONTINUE.matcher(done);
            assertThat(next.find()).as("continue link").isTrue();
            afterLogin = next.group(1).replace("&amp;", "&");
        }

        MvcResult code = mvc.perform(
                        get(URI.create(afterLogin)).session(session).accept(MediaType.TEXT_HTML))
                .andReturn();
        URI redirect = URI.create(code.getResponse().getRedirectedUrl());
        assertThat(redirect.toString()).startsWith(callback).contains("state=st-1");
        String authCode = java.util.Arrays.stream(redirect.getQuery().split("&"))
                .filter(p -> p.startsWith("code="))
                .map(p -> java.net.URLDecoder.decode(p.substring(5), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow();

        MvcResult token = mvc.perform(post("/oauth2/token")
                        .param("grant_type", "authorization_code")
                        .param("code", authCode)
                        .param("redirect_uri", callback)
                        .param("client_id", client)
                        .param("code_verifier", verifier))
                .andReturn();
        return new Result(
                token.getResponse().getStatus(),
                json.readTree(token.getResponse().getContentAsString()),
                afterLogin,
                secret,
                codes,
                session);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
