package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.identity.account.application.AccountMail;
import com.mailpilot.identity.account.domain.Role;
import com.mailpilot.identity.account.domain.RoleRepository;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Base of the identity-service integration tests: one Spring context for all of them, on a PostgreSQL
 * database that is emptied once per run. Tests make their own users with unique addresses, so they do
 * not depend on each other; only the first Super Admin comes from the bootstrap configuration.
 */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_identity_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.identity.invitation-expiry-notice.enabled=false",
            "spring.flyway.clean-disabled=false",
            "mailpilot.identity.issuer=" + IdentityIntegrationTest.ISSUER,
            "mailpilot.identity.mail.host=",
            "mailpilot.identity.mail.log-links=false",
            "mailpilot.identity.sign-in-retention.enabled=false",
            "mailpilot.identity.bootstrap.enabled=true",
            "mailpilot.identity.bootstrap.admin.email=" + IdentityIntegrationTest.ROOT_EMAIL,
            "mailpilot.identity.bootstrap.admin.name=Root Admin",
            "mailpilot.identity.bootstrap.admin.password=" + IdentityIntegrationTest.ROOT_PASSWORD,
        })
@AutoConfigureMockMvc
@Import(IdentityIntegrationTest.CleanDatabase.class)
abstract class IdentityIntegrationTest {

    static final String ISSUER = "http://localhost:9081";
    static final String CLIENT = "mailpilot-web";
    static final String REDIRECT = "http://localhost:5173/auth/callback";
    static final String AFTER_LOGOUT = "http://localhost:5173/";
    static final String ROOT_EMAIL = "root@mailpilot.test";
    static final String ROOT_PASSWORD = "First-password-2026";
    static final String PASSWORD = "orange kettle river";
    static final String SESSION_COOKIE = "MAILPILOT_SESSION";

    private static final SecureRandom RANDOM = new SecureRandom();

    /** Empties the test database once per run, before the bootstrap creates the first Super Admin. */
    @TestConfiguration(proxyBeanMethods = false)
    static class CleanDatabase {
        @Bean
        FlywayMigrationStrategy cleanThenMigrate() {
            return (Flyway flyway) -> {
                flyway.clean();
                flyway.migrate();
            };
        }
    }

    @DynamicPropertySource
    static void keys(DynamicPropertyRegistry registry) {
        registry.add("mailpilot.identity.signing-key.private-key-location", TestSigningKeys::privateLocation);
        registry.add("mailpilot.identity.signing-key.public-key-location", TestSigningKeys::publicLocation);
    }

    @MockitoBean
    protected AccountMail mail;

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected UserAccountRepository users;

    @Autowired
    protected RoleRepository roles;

    @Autowired
    protected PasswordEncoder passwords;

    @Autowired
    protected TransactionTemplate tx;

    protected TestBrowser browser() {
        return new TestBrowser(mvc);
    }

    /** A unique address, so test runs and tests never collide. */
    protected static String email(String who) {
        return who + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    /** An ACTIVE user with {@link #PASSWORD} and the given default roles. */
    protected UUID createUser(String email, String... roleCodes) {
        return tx.execute(status -> {
            List<Role> granted = Arrays.stream(roleCodes)
                    .map(code -> roles.findByCode(code).orElseThrow())
                    .toList();
            UserAccount user = UserAccount.invite(email, "Test " + email.substring(0, email.indexOf('-')), granted);
            user.activateWithPassword(passwords.encode(PASSWORD), Instant.now());
            return users.save(user).getId();
        });
    }

    protected UUID roleId(String code) {
        return roles.findByCode(code).orElseThrow().getId();
    }

    /** An access token as identity-service would issue it, signed with its key. */
    protected static String bearer(UUID userId, List<String> roleCodes, String... perms) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(ISSUER)
                    .subject(userId.toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(900)))
                    .claim("name", "Tester")
                    .claim("email", "tester@example.com")
                    .claim("roles", roleCodes)
                    .claim("perms", List.of(perms))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner(TestSigningKeys.rsaKey()));
            return "Bearer " + jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected static String bearer(UUID userId, String... perms) {
        return bearer(userId, List.of(), perms);
    }

    record Tokens(String accessToken, String idToken, JsonNode accessClaims) {}

    /** The app's sign-in: authorization request, the sign-in form, then the code exchanged for tokens. */
    protected Tokens signIn(TestBrowser browser, String email, String password) throws Exception {
        Pkce pkce = new Pkce();
        MvcResult toLogin = browser.perform(get(authorize(pkce, false)).accept(MediaType.TEXT_HTML));
        assertThat(toLogin.getResponse().getRedirectedUrl()).endsWith("/login");

        MvcResult loggedIn = submitLogin(browser, email, password);
        String back = loggedIn.getResponse().getRedirectedUrl();
        assertThat(back).as("back to the authorization request").contains("/oauth2/authorize");

        return codeToTokens(browser, URI.create(back), pkce);
    }

    protected MvcResult submitLogin(TestBrowser browser, String email, String password) throws Exception {
        return browser.perform(post("/login")
                .param("username", email)
                .param("password", password)
                .with(csrf()));
    }

    /** Follows an authorization request that should now issue a code, and exchanges the code. */
    protected Tokens codeToTokens(TestBrowser browser, URI authorizeUrl, Pkce pkce) throws Exception {
        MvcResult withCode = browser.perform(get(authorizeUrl).accept(MediaType.TEXT_HTML));
        UriComponents callback = UriComponentsBuilder.fromUriString(
                        withCode.getResponse().getRedirectedUrl())
                .build();
        assertThat(callback.toUriString()).startsWith(REDIRECT);
        String code = URLDecoder.decode(callback.getQueryParams().getFirst("code"), StandardCharsets.UTF_8);
        MvcResult token = exchange(code, pkce);
        assertThat(token.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(token.getResponse().getContentAsString());
        String access = body.path("access_token").asText();
        return new Tokens(access, body.path("id_token").asText(), claims(access));
    }

    protected MvcResult exchange(String code, Pkce pkce) throws Exception {
        return mvc.perform(post("/oauth2/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("code", code)
                        .param("redirect_uri", REDIRECT)
                        .param("client_id", CLIENT)
                        .param("code_verifier", pkce.verifier))
                .andReturn();
    }

    /** The silent renewal the app does every few minutes: prompt=none with the browser's session. */
    protected MvcResult renew(TestBrowser browser, Pkce pkce) throws Exception {
        return browser.perform(get(authorize(pkce, true)).accept(MediaType.TEXT_HTML));
    }

    protected static URI authorize(Pkce pkce, boolean silent) {
        UriComponentsBuilder b = UriComponentsBuilder.fromPath("/oauth2/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", CLIENT)
                .queryParam("redirect_uri", REDIRECT)
                .queryParam("scope", "openid profile email")
                .queryParam("state", "st4te")
                .queryParam("code_challenge", pkce.challenge)
                .queryParam("code_challenge_method", "S256");
        if (silent) {
            b.queryParam("prompt", "none");
        }
        return b.encode().build().toUri();
    }

    protected static String codeOf(MvcResult redirect) {
        String code = UriComponentsBuilder.fromUriString(redirect.getResponse().getRedirectedUrl())
                .build()
                .getQueryParams()
                .getFirst("code");
        return code == null ? null : URLDecoder.decode(code, StandardCharsets.UTF_8);
    }

    protected JsonNode claims(String jwt) throws Exception {
        return json.readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
    }

    protected long sessionsOf(UUID userId) {
        return jdbc.queryForObject(
                "select count(*) from identity_session where principal_name = ?", Long.class, userId.toString());
    }

    protected List<String> outcomes(UUID userId) {
        return jdbc.queryForList(
                "select outcome from sign_in_event where user_id = ? order by occurred_at, id", String.class, userId);
    }

    static final class Pkce {
        final String verifier;
        final String challenge;

        Pkce() {
            byte[] bytes = new byte[48];
            RANDOM.nextBytes(bytes);
            verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            try {
                challenge = Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(MessageDigest.getInstance("SHA-256")
                                .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
