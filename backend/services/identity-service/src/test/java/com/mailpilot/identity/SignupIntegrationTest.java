package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.identity.account.application.AccountUserDetailsService;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Self-service sign-up and email verification (plan 3.1) on real MySQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SignupIntegrationTest {

    private static final String PASSWORD = "Harbour#Lights42";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    UserAccountRepository accounts;

    @Autowired
    AccountUserDetailsService userDetails;

    private static String email() {
        return "founder-" + UUID.randomUUID() + "@acme.test";
    }

    private static MockHttpServletRequestBuilder signup(String email, String password, String address) {
        return post("/signup")
                .with(csrf())
                .with(r -> {
                    r.setRemoteAddr(address);
                    return r;
                })
                .param("name", "Asha Rao")
                .param("email", email)
                .param("companyName", "Acme Retail")
                .param("password", password)
                .param("acceptedTerms", "true")
                .param("timeZone", "Asia/Kolkata");
    }

    private JsonNode outbox(String type, UUID aggregateId) throws Exception {
        List<String> rows = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE event_type = ? AND aggregate_id = ? ORDER BY occurred_at DESC")
                .params(type, UuidBytes.toBytes(aggregateId))
                .query(String.class)
                .list();
        return rows.isEmpty() ? null : json.readTree(rows.get(0));
    }

    private static String token(JsonNode verification) {
        String url = verification.get("verifyUrl").asText();
        assertThat(url).startsWith("http://localhost/test-issuer/verify-email?token=");
        return url.substring(url.indexOf("token=") + 6);
    }

    @Test
    void signupPageIsPublicAndNotCached() throws Exception {
        mvc.perform(get("/signup"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Create your company account")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
    }

    @Test
    void invalidFormShowsFieldErrorsAndNeverEchoesThePassword() throws Exception {
        String body = mvc.perform(post("/signup")
                        .with(csrf())
                        .with(r -> {
                            r.setRemoteAddr("10.0.0.1");
                            return r;
                        })
                        .param("name", "Asha Rao")
                        .param("email", "not-an-email")
                        .param("companyName", "")
                        .param("password", "short1"))
                .andExpect(status().isBadRequest())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(body)
                .contains("Enter a valid email address")
                .contains("Enter your company name.")
                .contains("Use at least 10 characters.")
                .contains("Accept the terms of service")
                .doesNotContain("short1");
    }

    @Test
    void signupCreatesAPendingOwnerAndVerificationActivatesIt() throws Exception {
        String email = email();
        mvc.perform(signup(email, PASSWORD, "10.0.0.2"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Check your email")));

        UserAccount owner =
                accounts.findActiveByEmail(UserAccount.normalize(email)).orElseThrow();
        assertThat(owner.getStatus()).isEqualTo(UserStatus.PENDING_VERIFICATION);
        assertThat(owner.getTenantId()).isNotNull();
        assertThat(userDetails.loadUserByUsername(email).isEnabled())
                .as("cannot sign in yet")
                .isFalse();

        JsonNode signupEvent = outbox("TenantSignupRequested", owner.getTenantId());
        assertThat(signupEvent.get("companyName").asText()).isEqualTo("Acme Retail");
        assertThat(signupEvent.get("ownerUserId").asText())
                .isEqualTo(owner.getId().toString());
        assertThat(signupEvent.get("timeZone").asText()).isEqualTo("Asia/Kolkata");
        assertThat(jdbc.sql(
                                "SELECT COUNT(*) FROM outbox_event WHERE event_type = 'TenantSignupRequested' AND tenant_id = ?")
                        .param(UuidBytes.toBytes(owner.getTenantId()))
                        .query(Long.class)
                        .single())
                .as("published in the new tenant's context")
                .isEqualTo(1L);

        String token = token(outbox("EmailVerificationRequested", owner.getId()));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM email_verification WHERE token_hash = ?")
                        .param(com.mailpilot.common.crypto.Hashing.tokenHash(token))
                        .query(Long.class)
                        .single())
                .as("only the hash is stored")
                .isEqualTo(1L);

        mvc.perform(get("/verify-email").param("token", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Your email is verified")));
        assertThat(accounts.findById(owner.getId()).orElseThrow().getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(userDetails.loadUserByUsername(email).isEnabled()).isTrue();

        mvc.perform(get("/verify-email").param("token", token))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Already verified")));
    }

    @Test
    void signingUpAgainWithTheSameEmailRevealsNothingAndCreatesNothing() throws Exception {
        String email = email();
        mvc.perform(signup(email, PASSWORD, "10.0.0.3")).andExpect(status().isOk());
        UserAccount first =
                accounts.findActiveByEmail(UserAccount.normalize(email)).orElseThrow();

        mvc.perform(signup(email, "Another#Pass77", "10.0.0.3"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Check your email")));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM user_account WHERE email_normalized = ?")
                        .param(UserAccount.normalize(email))
                        .query(Long.class)
                        .single())
                .isEqualTo(1L);
        assertThat(accounts.findById(first.getId()).orElseThrow().getTenantId()).isEqualTo(first.getTenantId());
    }

    @Test
    void resendReplacesTheOldLinkAndExpiredOrUnknownLinksFail() throws Exception {
        String email = email();
        mvc.perform(signup(email, PASSWORD, "10.0.0.4")).andExpect(status().isOk());
        UserAccount owner =
                accounts.findActiveByEmail(UserAccount.normalize(email)).orElseThrow();
        String first = token(outbox("EmailVerificationRequested", owner.getId()));

        mvc.perform(post("/verify-email/resend").with(csrf()).param("email", email))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("a new link is on its way")));
        String second = token(outbox("EmailVerificationRequested", owner.getId()));
        assertThat(second).isNotEqualTo(first);

        mvc.perform(get("/verify-email").param("token", first))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("This link doesn't work")));
        mvc.perform(get("/verify-email").param("token", "made-up"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("This link doesn't work")));

        jdbc.sql("UPDATE email_verification SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE user_id = ?")
                .param(UuidBytes.toBytes(owner.getId()))
                .update();
        mvc.perform(get("/verify-email").param("token", second))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("This link has expired")));
        assertThat(accounts.findById(owner.getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.PENDING_VERIFICATION);
    }

    @Test
    void passwordPolicyMatchesTheReference() {
        assertThat(PasswordPolicy.violations("Harbour#Lights42", "asha@acme.test", "Asha Rao"))
                .isEmpty();
        assertThat(PasswordPolicy.violations("password123", null, null))
                .contains("This password is too easy to guess.");
        assertThat(PasswordPolicy.violations("ashaharbour9", "asha@acme.test", "Asha Rao"))
                .contains("Do not use your email address or name in the password.");
        assertThat(PasswordPolicy.violations("onlyletters", null, null))
                .contains("Include at least one letter and one digit.");
    }
}
