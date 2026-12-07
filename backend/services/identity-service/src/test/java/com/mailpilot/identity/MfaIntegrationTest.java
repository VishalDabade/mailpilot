package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.PermissionCatalog;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.mfa.application.MfaService;
import com.mailpilot.identity.mfa.application.MfaService.Check;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** Two-step sign-in (plan 9.1) on real MySQL: sign-in step, lockout, recovery codes, policy, APIs. */
@MailPilotIntegrationTest
class MfaIntegrationTest {

    private static final String WEB = "mailpilot-web";
    private static final String WEB_CALLBACK = "http://localhost:5174/auth/callback";
    private static final String PASSWORD = "Harbour#Lights42";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    MfaService mfa;

    private UserAccount person(UUID tenant, String role) {
        return provisioning
                .createTenantUser(tenant, "mfa-" + UUID.randomUUID() + "@acme.test", "Maya Mehta", PASSWORD, role, null)
                .orElseThrow();
    }

    /** Turns MFA on through the service, as the setup would; returns the secret. */
    private String enrolled(UserAccount user) {
        String secret = mfa.startEnrollment(user.getId()).secret();
        assertThat(mfa.confirmEnrollment(user.getId(), SignInFlow.currentCode(secret, 0)))
                .hasSize(10);
        return secret;
    }

    private SignInFlow.Result signIn(UserAccount user, java.util.function.Supplier<String> code) throws Exception {
        return new SignInFlow(mvc, json).signIn(WEB, WEB_CALLBACK, user.getEmail(), PASSWORD, code);
    }

    private JsonNode claims(SignInFlow.Result r) throws Exception {
        String payload = r.body().get("access_token").asText().split("\\.")[1];
        return json.readTree(new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8));
    }

    private static String as(UserAccount user, String... roles) {
        return TestJwt.tenantUser(user.getTenantId(), user.getId())
                .roles(roles)
                .perms(PermissionCatalog.TENANT.toArray(String[]::new))
                .bearer();
    }

    private List<String> outcomes(UserAccount user) {
        // Sign-in history spans companies (unknown emails have none), so the test reads it platform-wide.
        try (var ignored =
                com.mailpilot.common.tenant.guard.SqlTenantGuard.platformScope("test reads sign-in history")) {
            return jdbc.sql("SELECT outcome FROM sign_in_event WHERE user_id = ? ORDER BY occurred_at")
                    .param(UuidBytes.toBytes(user.getId()))
                    .query(String.class)
                    .list();
        }
    }

    private JsonNode lastEvent(String type, UUID userId) throws Exception {
        List<String> rows = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE event_type = ? AND aggregate_id = ? ORDER BY occurred_at DESC")
                .params(type, UuidBytes.toBytes(userId))
                .query(String.class)
                .list();
        return rows.isEmpty() ? null : json.readTree(rows.get(0));
    }

    @Test
    void aCorrectPasswordAloneDoesNotSignInAndTheCodeAddsOtpToTheToken() throws Exception {
        UserAccount user = person(UuidV7.next(), SystemRoles.VIEWER);
        String secret = enrolled(user);

        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("username", user.getEmail())
                        .param("password", PASSWORD))
                .andExpect(redirectedUrl("/login/mfa"));
        assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT"))
                .as("not signed in yet")
                .isNull();

        SignInFlow.Result r = signIn(user, () -> SignInFlow.currentCode(secret, 1));
        assertThat(r.status()).isEqualTo(200);
        assertThat(claims(r).get("amr").toString()).isEqualTo("[\"pwd\",\"otp\"]");
        assertThat(outcomes(user)).contains("PASSWORD_ACCEPTED", "MFA_SUCCESS");

        String stored = jdbc.sql("SELECT secret_encrypted FROM mfa_credential WHERE user_id = ?")
                .param(UuidBytes.toBytes(user.getId()))
                .query(String.class)
                .single();
        assertThat(stored).as("secret encrypted at rest").doesNotContain(secret);
    }

    @Test
    void wrongCodesLockTheAccountEvenWhenThePasswordIsEnteredAgain() throws Exception {
        UserAccount user = person(UuidV7.next(), SystemRoles.VIEWER);
        String secret = enrolled(user);
        for (int i = 0; i < 5; i++) {
            assertThat(signIn(user, () -> "000000").status())
                    .as("attempt " + (i + 1))
                    .isEqualTo(401);
        }
        assertThat(outcomes(user)).contains("MFA_LOCKED_NOW").doesNotContain("SUCCESS");
        assertThat(signIn(user, () -> SignInFlow.currentCode(secret, 1)).status())
                .as("locked: even the right code is refused")
                .isEqualTo(401);
    }

    @Test
    void codesAndRecoveryCodesWorkOnlyOnce() {
        UserAccount user = person(UuidV7.next(), SystemRoles.VIEWER);
        String secret = mfa.startEnrollment(user.getId()).secret();
        List<String> recovery = mfa.confirmEnrollment(user.getId(), SignInFlow.currentCode(secret, 0));

        assertThat(mfa.verify(user.getId(), SignInFlow.currentCode(secret, 0)))
                .as("replayed")
                .isEqualTo(Check.WRONG);
        assertThat(mfa.verify(user.getId(), SignInFlow.currentCode(secret, 1))).isEqualTo(Check.CODE);
        assertThat(mfa.verify(user.getId(), recovery.get(0).toUpperCase())).isEqualTo(Check.RECOVERY_CODE);
        assertThat(mfa.verify(user.getId(), recovery.get(0))).isEqualTo(Check.WRONG);
        assertThat(mfa.status(user.getId()).recoveryCodesLeft()).isEqualTo(9);
    }

    @Test
    void aCompanyRuleMakesEveryoneSetItUpAndKeepsItOn() throws Exception {
        UserAccount owner = person(UuidV7.next(), SystemRoles.TENANT_OWNER);
        mvc.perform(put("/api/v1/identity/security-policy")
                        .header("Authorization", as(owner, SystemRoles.TENANT_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mfaRequired\":true}"))
                .andExpect(status().isOk());

        SignInFlow.Result r = signIn(owner, () -> "000000");
        assertThat(r.setupSecret()).as("setup required at sign-in").isNotNull();
        assertThat(r.recoveryCodes()).hasSize(10);
        assertThat(r.status()).isEqualTo(200);
        assertThat(claims(r).get("amr").toString()).contains("otp");

        mvc.perform(get("/api/v1/identity/me/mfa").header("Authorization", as(owner, SystemRoles.TENANT_OWNER)))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.required").value(true));
        mvc.perform(post("/api/v1/identity/me/mfa:disable")
                        .header("Authorization", as(owner, SystemRoles.TENANT_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + SignInFlow.currentCode(r.setupSecret(), 1) + "\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void peopleSetItUpAndTurnItOffThemselvesWithACode() throws Exception {
        UserAccount user = person(UuidV7.next(), SystemRoles.VIEWER);
        String token = as(user, SystemRoles.VIEWER);
        String enrolled = mvc.perform(
                        post("/api/v1/identity/me/mfa/totp:enroll").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.qrCode").value(org.hamcrest.Matchers.startsWith("data:image/png;base64,")))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String secret = json.readTree(enrolled).at("/data/secret").asText();

        mvc.perform(post("/api/v1/identity/me/mfa/totp:confirm")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"000000\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/identity/me/mfa/totp:confirm")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + SignInFlow.currentCode(secret, 0) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recoveryCodes.length()").value(10));
        mvc.perform(post("/api/v1/identity/me/mfa/totp:enroll").header("Authorization", token))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/api/v1/identity/me/mfa:disable")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + SignInFlow.currentCode(secret, 1) + "\"}"))
                .andExpect(status().isNoContent());
        assertThat(mfa.isEnabled(user.getId())).isFalse();
        assertThat(lastEvent("MfaDisabled", user.getId()).get("by").asText()).isEqualTo("SELF");
    }

    @Test
    void adminsResetItForOthersButNotAcrossCompaniesOrForOwnersUnlessOwner() throws Exception {
        UUID tenant = UuidV7.next();
        UserAccount owner = person(tenant, SystemRoles.TENANT_OWNER);
        UserAccount admin = person(tenant, SystemRoles.TENANT_ADMIN);
        UserAccount member = person(tenant, SystemRoles.VIEWER);
        UserAccount stranger = person(UuidV7.next(), SystemRoles.TENANT_OWNER);
        enrolled(owner);
        enrolled(member);

        mvc.perform(post("/api/v1/identity/users/" + member.getId() + "/mfa:reset")
                        .header("Authorization", as(stranger, SystemRoles.TENANT_OWNER)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/identity/users/" + owner.getId() + "/mfa:reset")
                        .header("Authorization", as(admin, SystemRoles.TENANT_ADMIN)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/identity/users/" + owner.getId() + "/mfa:reset")
                        .header("Authorization", as(owner, SystemRoles.TENANT_OWNER)))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(get("/api/v1/identity/users/" + member.getId())
                        .header("Authorization", as(admin, SystemRoles.TENANT_ADMIN)))
                .andExpect(jsonPath("$.data.mfaEnabled").value(true));
        mvc.perform(post("/api/v1/identity/users/" + member.getId() + "/mfa:reset")
                        .header("Authorization", as(admin, SystemRoles.TENANT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mfaEnabled").value(false));
        assertThat(mfa.isEnabled(member.getId())).isFalse();
        JsonNode event = lastEvent("MfaDisabled", member.getId());
        assertThat(event.get("by").asText()).isEqualTo("ADMIN");
        assertThat(event.get("email").asText()).isEqualTo(member.getEmail());
        assertThat(mfa.isEnabled(owner.getId())).isTrue();
    }
}
