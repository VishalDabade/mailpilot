package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.identity.account.application.AccountSeeder;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** The sign-in process on real MySQL: PKCE login, token claims, lockout, disabled accounts, closed paths. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SignInIntegrationTest {

    private static final String PASSWORD = "Correct#Horse9";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    AccountSeeder seeder;

    @Autowired
    UserAccountRepository accounts;

    private SignInFlow.Result signIn(String email, String password) throws Exception {
        return new SignInFlow(mvc, json).signIn(email, password);
    }

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@test.local";
    }

    private UserAccount companyUser(UUID tenant, String email) {
        seeder.ensureCompanyUser(tenant, email, "Test User", PASSWORD);
        return accounts.findByEmailNormalized(UserAccount.normalize(email)).orElseThrow();
    }

    @Test
    void companyUserSignsInWithPkceAndGetsTheirClaims() throws Exception {
        UUID tenant = UUID.randomUUID();
        String email = email("owner");
        UserAccount owner = companyUser(tenant, email);

        SignInFlow.Result r = signIn(email.toUpperCase(), PASSWORD);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().has("refresh_token")).isFalse();
        Jwt access = jwtDecoder.decode(r.body().get("access_token").asText());
        assertThat(access.getSubject()).isEqualTo(owner.getId().toString());
        assertThat(access.getClaimAsString("user_type")).isEqualTo("TENANT");
        assertThat(access.getClaimAsString("tenant_id")).isEqualTo(tenant.toString());
        assertThat(access.getClaimAsString("email")).isEqualTo(email);
        assertThat(access.getClaimAsString("name")).isEqualTo("Test User");
        assertThat(access.getIssuer().toString()).isEqualTo("http://localhost/test-issuer");
        Jwt id = jwtDecoder.decode(r.body().get("id_token").asText());
        assertThat(id.getClaimAsString("tenant_id")).isEqualTo(tenant.toString());

        UserAccount after = accounts.findById(owner.getId()).orElseThrow();
        assertThat(after.getLastLoginAt()).isNotNull();
        assertThat(after.getFailedAttempts()).isZero();
    }

    @Test
    void staffSignInHasNoCompany() throws Exception {
        SignInFlow.Result r = signIn("platform-admin@test.local", "Platform#Test2026");

        assertThat(r.status()).isEqualTo(200);
        Jwt access = jwtDecoder.decode(r.body().get("access_token").asText());
        assertThat(access.getClaimAsString("user_type")).isEqualTo("PLATFORM");
        assertThat(access.hasClaim("tenant_id")).isFalse();
    }

    @Test
    void wrongPasswordIsRefusedAndFiveInARowLockTheAccount() throws Exception {
        String email = email("locked");
        UserAccount user = companyUser(UUID.randomUUID(), email);

        for (int i = 0; i < 5; i++) {
            assertThat(signIn(email, "Wrong#Password1").status()).isEqualTo(401);
        }
        UserAccount locked = accounts.findById(user.getId()).orElseThrow();
        assertThat(locked.getLockedUntil()).isNotNull();

        // Locked: even the right password is refused.
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void unknownEmailIsRefused() throws Exception {
        assertThat(signIn(email("nobody"), PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void disabledAccountIsRefused() throws Exception {
        String email = email("disabled");
        UserAccount user = companyUser(UUID.randomUUID(), email);
        user.disable();
        accounts.save(user);

        assertThat(signIn(email, PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void discoveryJwksAndLoginPageArePublic() throws Exception {
        mvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("http://localhost/test-issuer"));
        mvc.perform(get("/oauth2/jwks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"));
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void everythingElseIsClosed() throws Exception {
        // Signed out: the browser is sent to the sign-in page.
        mvc.perform(get("/anything").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/login")));
        // Signed in: still refused, the service exposes nothing else.
        mvc.perform(get("/anything").with(user("someone")).accept(MediaType.TEXT_HTML))
                .andExpect(status().isForbidden());
        mvc.perform(get("/actuator/env").with(user("someone"))).andExpect(status().isForbidden());
    }
}
