package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.PermissionCatalog;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.mfa.application.Totp;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Two-step sign-in switched off (the setting until the project end): nobody is asked for a code. */
@MailPilotIntegrationTest
@TestPropertySource(properties = "mailpilot.identity.mfa-enabled=false")
class MfaSwitchedOffIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    EnvelopeEncryptor encryptor;

    private String amr(SignInFlow.Result r) throws Exception {
        String payload = r.body().get("access_token").asText().split("[.]")[1];
        return json.readTree(new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8))
                .get("amr")
                .toString();
    }

    @Test
    void platformOperatorsSignInWithoutSetup() throws Exception {
        SignInFlow.Result r = new SignInFlow(mvc, json)
                .signIn(
                        "mailpilot-admin",
                        "http://localhost:5174/platform/auth/callback",
                        "platform-admin@test.local",
                        "Platform#Test2026",
                        () -> "000000");
        assertThat(r.setupSecret()).isNull();
        assertThat(r.status()).isEqualTo(200);
        assertThat(amr(r)).isEqualTo("[\"pwd\"]");
    }

    @Test
    void someoneWhoTurnedItOnEarlierIsNotAskedForACode() throws Exception {
        UserAccount user = provisioning
                .createTenantUser(
                        UuidV7.next(),
                        "off-" + UUID.randomUUID() + "@acme.test",
                        "Ravi",
                        "Harbour#Lights42",
                        SystemRoles.VIEWER,
                        null)
                .orElseThrow();
        jdbc.sql(
                        "INSERT INTO mfa_credential (id, user_id, type, secret_encrypted, confirmed_at, created_at) VALUES (?, ?, 'TOTP', ?, ?, ?)")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        UuidBytes.toBytes(user.getId()),
                        encryptor.encrypt(Totp.newSecret(), "mfa:" + user.getId()),
                        Timestamp.from(Instant.now()),
                        Timestamp.from(Instant.now()))
                .update();

        SignInFlow.Result r = new SignInFlow(mvc, json)
                .signIn(
                        "mailpilot-web",
                        "http://localhost:5174/auth/callback",
                        user.getEmail(),
                        "Harbour#Lights42",
                        () -> "000000");
        assertThat(r.status()).isEqualTo(200);

        String token = TestJwt.tenantUser(user.getTenantId(), user.getId())
                .roles(SystemRoles.TENANT_OWNER)
                .perms(PermissionCatalog.TENANT.toArray(String[]::new))
                .bearer();
        mvc.perform(get("/api/v1/identity/me/mfa").header("Authorization", token))
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.required").value(false));
        mvc.perform(post("/api/v1/identity/me/mfa/totp:enroll").header("Authorization", token))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/identity/security-policy")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mfaRequired\":true}"))
                .andExpect(status().isUnprocessableEntity());
    }
}
