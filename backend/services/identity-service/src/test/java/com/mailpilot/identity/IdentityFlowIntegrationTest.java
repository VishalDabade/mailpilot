package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.tenant.guard.TenantGuardViolationException;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.AccessClaims;
import com.mailpilot.identity.access.application.AccessResolver;
import com.mailpilot.identity.access.application.SystemRoleSeeder;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.access.domain.RoleAssignment;
import com.mailpilot.identity.access.domain.RoleAssignmentRepository;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** Phase 1 identity checks on real MySQL: PKCE login, claims, client/user-type rules, lockout, history. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityFlowIntegrationTest {

    private static final String WEB = "mailpilot-web";
    private static final String ADMIN = "mailpilot-admin";
    private static final String WEB_CALLBACK = "http://localhost:5174/auth/callback";
    private static final String ADMIN_CALLBACK = "http://localhost:5174/platform/auth/callback";
    private static final String PASSWORD = "Correct#Horse9";

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    AccessResolver accessResolver;

    @Autowired
    SystemRoleSeeder roles;

    @Autowired
    RoleAssignmentRepository assignments;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    com.mailpilot.identity.account.domain.UserAccountRepository accounts;

    @Autowired
    com.mailpilot.identity.mfa.application.MfaService mfa;

    private Jwt decoder(SignInFlow.Result r) {
        return jwtDecoder.decode(r.body().get("access_token").asText());
    }

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@test.local";
    }

    private UserAccount tenantUser(UUID tenant, String email, String role, UUID workspace) {
        return provisioning
                .createTenantUser(tenant, email, "Test User", PASSWORD, role, workspace)
                .orElseThrow();
    }

    // ---- browser flow helpers --------------------------------------------------------------------

    private record Tokens(int status, JsonNode body) {
        Jwt access(JwtDecoder decoder) {
            return decoder.decode(body.get("access_token").asText());
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /** Authorization code + PKCE exactly as the browser does it; returns the token endpoint response. */
    private Tokens signIn(String client, String callback, String email, String password) throws Exception {
        SignInFlow.Result r = new SignInFlow(mvc, json).signIn(client, callback, email, password, () -> "000000");
        return new Tokens(r.status(), r.body());
    }

    // ---- tests -----------------------------------------------------------------------------------

    @Test
    void tenantOwnerSignsInWithPkceAndGetsTheClaimContract() throws Exception {
        UUID tenant = UUID.randomUUID();
        UUID ws1 = UuidV7.next();
        UUID ws2 = UuidV7.next();
        provisioning.upsertWorkspace(tenant, ws1, "ACTIVE");
        provisioning.upsertWorkspace(tenant, ws2, "ACTIVE");
        provisioning.upsertWorkspace(tenant, UuidV7.next(), "DELETED");
        provisioning.upsertWorkspace(UUID.randomUUID(), UuidV7.next(), "ACTIVE");
        String email = email("owner");
        UserAccount owner = tenantUser(tenant, email, SystemRoles.TENANT_OWNER, null);
        // platform-service announced the company's plan (module 5.6).
        assertThat(dispatcher.dispatch(new EventEnvelope(
                        UuidV7.next(),
                        "EntitlementsChanged",
                        1,
                        Instant.now(),
                        "Tenant",
                        tenant,
                        tenant,
                        null,
                        null,
                        null,
                        json.valueToTree(Map.of(
                                "tenantId", tenant.toString(),
                                "planCode", "GROWTH_M",
                                "status", "ACTIVE",
                                "limits", Map.of("USERS", Map.of("limit", 10, "enforcement", "HARD")),
                                "features", List.of("ab_testing", "automation"))))))
                .isEqualTo(1);

        Tokens tokens = signIn(WEB, WEB_CALLBACK, email.toUpperCase(), PASSWORD);
        assertThat(tokens.status()).isEqualTo(200);
        assertThat(tokens.body().has("refresh_token"))
                .as("browsers get no refresh token")
                .isFalse();
        Jwt at = tokens.access(jwtDecoder);

        assertThat(at.getSubject()).isEqualTo(owner.getId().toString());
        assertThat(at.getIssuer().toString()).isEqualTo("http://localhost/test-issuer");
        assertThat(at.getClaimAsString("user_type")).isEqualTo("TENANT");
        assertThat(at.getClaimAsString("tenant_id")).isEqualTo(tenant.toString());
        assertThat(at.getClaimAsStringList("roles")).containsExactly("TENANT_OWNER");
        assertThat(at.getClaimAsStringList("perms"))
                .contains("contact.view", "campaign.send", "billing.manage")
                .noneMatch(p -> p.startsWith("platform."));
        assertThat(at.getClaimAsStringList("perm_scopes")).isEmpty();
        assertThat(at.getClaimAsStringList("ws")).containsExactlyInAnyOrder(ws1.toString(), ws2.toString());
        assertThat(at.getClaimAsStringList("amr")).containsExactly("pwd");
        assertThat(at.getClaimAsString("plan")).isEqualTo("GROWTH_M");
        assertThat(at.getClaimAsStringList("features")).containsExactly("ab_testing", "automation");
        assertThat(at.getClaims()).doesNotContainKey("email");
        assertThat(at.getExpiresAt()).isBefore(Instant.now().plusSeconds(11 * 60));

        Jwt id = jwtDecoder.decode(tokens.body().get("id_token").asText());
        assertThat(id.getClaimAsString("email")).isEqualTo(email);

        mvc.perform(get("/api/v1/identity/me")
                        .header(
                                "Authorization",
                                "Bearer " + tokens.body().get("access_token").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.userType").value("TENANT"))
                .andExpect(jsonPath("$.data.workspaceIds.length()").value(2))
                .andExpect(jsonPath("$.data.lastLoginAt").isNotEmpty());
    }

    @Test
    void workspaceRoleBecomesScopedPermissionsAndExpiredRolesAreIgnored() {
        UUID tenant = UUID.randomUUID();
        UUID wsA = UuidV7.next();
        UUID wsB = UuidV7.next();
        provisioning.upsertWorkspace(tenant, wsA, "ACTIVE");
        provisioning.upsertWorkspace(tenant, wsB, "ACTIVE");
        UserAccount user = tenantUser(tenant, email("cm"), SystemRoles.CAMPAIGN_MANAGER, wsA);
        tx.executeWithoutResult(s -> assignments.save(new RoleAssignment(
                tenant,
                user.getId(),
                roles.systemRole(SystemRoles.TENANT_ADMIN),
                null,
                Instant.now().minusSeconds(60),
                null)));

        AccessClaims claims = accessResolver.resolve(tenant, user.getId());

        assertThat(claims.roles()).containsExactly("CAMPAIGN_MANAGER");
        assertThat(claims.permissions()).isEmpty();
        assertThat(claims.permissionScopes())
                .contains("campaign.send@WS:" + wsA, "contact.view@WS:" + wsA)
                .doesNotContain("campaign.approve@WS:" + wsA);
        assertThat(claims.workspaces()).containsExactly(wsA);
        assertThat(accessResolver.resolve(UUID.randomUUID(), user.getId()).roles())
                .as("other tenant")
                .isEmpty();
    }

    @Test
    void platformOperatorUsesOnlyTheAdminClient() throws Exception {
        // Platform operators must use two-step sign-in: start from "not set up" so the setup runs.
        UUID adminId = accounts.findActiveByEmail("platform-admin@test.local")
                .orElseThrow()
                .getId();
        mfa.reset(adminId);
        SignInFlow.Result admin = new SignInFlow(mvc, json)
                .signIn(ADMIN, ADMIN_CALLBACK, "platform-admin@test.local", "Platform#Test2026", () -> "000000");
        assertThat(admin.setupSecret()).as("setup was required").isNotNull();
        assertThat(admin.recoveryCodes()).hasSize(10);
        assertThat(admin.status()).isEqualTo(200);
        Jwt at = decoder(admin);
        assertThat(at.getClaimAsStringList("amr")).containsExactly("pwd", "otp");
        assertThat(at.getClaimAsString("user_type")).isEqualTo("PLATFORM");
        assertThat(at.getClaims()).doesNotContainKey("tenant_id");
        assertThat(at.getClaimAsStringList("perms"))
                .contains("platform.tenant.manage", "platform.plan.manage")
                .allMatch(p -> p.startsWith("platform."));
        assertThat(at.getClaimAsStringList("ws")).isEmpty();

        SignInFlow.Result viaWebApp = new SignInFlow(mvc, json)
                .signIn(
                        WEB,
                        WEB_CALLBACK,
                        "platform-admin@test.local",
                        "Platform#Test2026",
                        () -> SignInFlow.currentCode(
                                admin.setupSecret(), 1)); // the current step's code was used by the setup
        assertThat(viaWebApp.status()).isEqualTo(400);
        assertThat(viaWebApp.body().get("error").asText()).isEqualTo("access_denied");
    }

    @Test
    void tenantUserCannotUseThePlatformConsoleClient() throws Exception {
        String email = email("viewer");
        tenantUser(UUID.randomUUID(), email, SystemRoles.VIEWER, null);
        Tokens tokens = signIn(ADMIN, ADMIN_CALLBACK, email, PASSWORD);
        assertThat(tokens.status()).isEqualTo(400);
        assertThat(tokens.body().get("error").asText()).isEqualTo("access_denied");
    }

    private List<String> outcomes(String email) {
        // Sign-in history spans companies (unknown emails have none), so the test reads it platform-wide.
        try (var ignored =
                com.mailpilot.common.tenant.guard.SqlTenantGuard.platformScope("test reads sign-in history")) {
            return jdbc.sql("SELECT outcome FROM sign_in_event WHERE email_hash = ? ORDER BY occurred_at, id")
                    .param(Hashing.emailHash(email))
                    .query(String.class)
                    .list();
        }
    }

    @Test
    void fiveWrongPasswordsLockTheAccountAndHistoryIsRecorded() throws Exception {
        String email = email("lock");
        tenantUser(UUID.randomUUID(), email, SystemRoles.VIEWER, null);
        for (int i = 0; i < 5; i++) {
            assertThat(signIn(WEB, WEB_CALLBACK, email, "wrong-" + i).status()).isEqualTo(401);
        }
        assertThat(signIn(WEB, WEB_CALLBACK, email, PASSWORD).status())
                .as("locked even with the right password")
                .isEqualTo(401);
        assertThat(outcomes(email))
                .containsExactly(
                        "BAD_CREDENTIALS",
                        "BAD_CREDENTIALS",
                        "BAD_CREDENTIALS",
                        "BAD_CREDENTIALS",
                        "LOCKED_NOW",
                        "LOCKED");
    }

    @Test
    void successfulSignInResetsTheFailureCount() throws Exception {
        String email = email("reset");
        tenantUser(UUID.randomUUID(), email, SystemRoles.VIEWER, null);
        for (int i = 0; i < 4; i++) {
            signIn(WEB, WEB_CALLBACK, email, "wrong");
        }
        assertThat(signIn(WEB, WEB_CALLBACK, email, PASSWORD).status()).isEqualTo(200);
        assertThat(signIn(WEB, WEB_CALLBACK, email, "wrong").status()).isEqualTo(401);
        assertThat(signIn(WEB, WEB_CALLBACK, email, PASSWORD).status())
                .as("counter was reset")
                .isEqualTo(200);
        assertThat(outcomes(email)).endsWith("SUCCESS", "BAD_CREDENTIALS", "SUCCESS");
    }

    @Test
    void unknownEmailGetsTheSameAnswerAndIsRecorded() throws Exception {
        String email = email("nobody");
        assertThat(signIn(WEB, WEB_CALLBACK, email, PASSWORD).status()).isEqualTo(401);
        assertThat(outcomes(email)).containsExactly("UNKNOWN_USER");
        Integer withUser = jdbc.sql(
                        "SELECT COUNT(*) FROM sign_in_event WHERE tenant_id IS NULL AND email_hash = ? AND user_id IS NOT NULL")
                .param(Hashing.emailHash(email))
                .query(Integer.class)
                .single();
        assertThat(withUser).isZero();
    }

    @Test
    void discoveryAndJwksArePublic() throws Exception {
        mvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("http://localhost/test-issuer"))
                .andExpect(jsonPath("$.code_challenge_methods_supported[0]").value("S256"));
        mvc.perform(get("/oauth2/jwks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"));
    }

    @Test
    void loginPageRendersWithCsrfAndSecurityHeaders() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                                "Content-Security-Policy",
                                org.hamcrest.Matchers.containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("name=\"_csrf\"", "Sign in", "Work email", "/js/login.js"));
        mvc.perform(get("/js/login.js")).andExpect(status().isOk());
        mvc.perform(get("/css/auth.css")).andExpect(status().isOk());
    }

    @Test
    void peopleOfASuspendedCompanyCannotSignIn() throws Exception {
        UUID tenant = UuidV7.next();
        String email = email("suspended");
        tenantUser(tenant, email, SystemRoles.TENANT_OWNER, null);
        jdbc.sql(
                        "INSERT INTO tenant_state (tenant_id, code, status, updated_at) VALUES (?, 'sus-000001', 'SUSPENDED', UTC_TIMESTAMP(6))")
                .param(UuidBytes.toBytes(tenant))
                .update();

        assertThat(signIn(WEB, WEB_CALLBACK, email, PASSWORD).status()).isEqualTo(401);

        jdbc.sql("UPDATE tenant_state SET status = 'ACTIVE' WHERE tenant_id = ?")
                .param(UuidBytes.toBytes(tenant))
                .update();
        assertThat(signIn(WEB, WEB_CALLBACK, email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void apiNeedsABearerToken() throws Exception {
        mvc.perform(get("/api/v1/identity/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
    }

    @Test
    void roleAssignmentSqlWithoutTenantIsRejected() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> jdbc.sql("SELECT COUNT(*) FROM role_assignment WHERE user_id = ?")
                                .param(UuidBytes.toBytes(UUID.randomUUID()))
                                .query(Long.class)
                                .single())
                .isInstanceOf(TenantGuardViolationException.class);
    }
}
