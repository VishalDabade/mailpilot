package com.mailpilot.common.security.testapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mailpilot.common.security.web.AccessDeniedRecorder.Outcome;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Token checks, permissions, the access log hook and the OWN scope for every service (plan F-01). */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_security_test",
            "mailpilot.service-prefix=sectest",
            "mailpilot.events.create-schema=true",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.security.public-paths=/api/public/**",
        })
@AutoConfigureMockMvc
@Import(TestJwtConfiguration.class)
class SecurityIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void clearAccessLog() {
        SecurityTestApplication.DENIALS.clear();
    }

    @Test
    void noTokenIs401UnauthenticatedAndRecorded() throws Exception {
        mvc.perform(get("/api/v1/secure/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        assertThat(SecurityTestApplication.DENIALS).singleElement().satisfies(d -> {
            assertThat(d.outcome()).isEqualTo(Outcome.UNAUTHENTICATED);
            assertThat(d.path()).isEqualTo("/api/v1/secure/me");
            assertThat(d.userId()).isNull();
        });
    }

    @Test
    void forgedExpiredWrongIssuerOrGarbageTokensAre401InvalidToken() throws Exception {
        String[] bad = {
            TestJwt.user().signedByStranger().bearer(),
            TestJwt.user().expired().bearer(),
            TestJwt.user().issuer("https://evil.example").bearer(),
            "Bearer not.a.jwt",
        };
        for (String token : bad) {
            mvc.perform(get("/api/v1/secure/me").header("Authorization", token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("INVALID_TOKEN"));
        }
    }

    @Test
    void subjectThatIsNotAUuidIs401() throws Exception {
        mvc.perform(get("/api/v1/secure/me")
                        .header(
                                "Authorization",
                                TestJwt.user().claim("sub", "not-a-uuid").bearer()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_TOKEN"));
    }

    @Test
    void validTokenBindsUserAndActor() throws Exception {
        TestJwt.Builder token = TestJwt.user().email("asha@example.com");

        mvc.perform(get("/api/v1/secure/me").header("Authorization", token.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user").value(token.userId().toString()))
                .andExpect(jsonPath("$.data.email").value("asha@example.com"))
                .andExpect(jsonPath("$.data.actor").value(token.userId().toString()));
    }

    @Test
    void spoofedUserHeaderIs403() throws Exception {
        mvc.perform(get("/api/v1/secure/me")
                        .header("Authorization", TestJwt.user().bearer())
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("IDENTITY_MISMATCH"));
    }

    @Test
    void missingPermissionIs403AndRecordedGrantedPermissionIs200() throws Exception {
        TestJwt.Builder viewer = TestJwt.user().perms("campaign.campaign.view");
        mvc.perform(get("/api/v1/secure/contacts").header("Authorization", viewer.bearer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("PERMISSION_DENIED"));
        assertThat(SecurityTestApplication.DENIALS).singleElement().satisfies(d -> {
            assertThat(d.outcome()).isEqualTo(Outcome.DENIED);
            assertThat(d.userId()).isEqualTo(viewer.userId());
            assertThat(d.permission()).isEqualTo("audience.contact.view");
            assertThat(d.method()).isEqualTo("GET");
        });

        mvc.perform(get("/api/v1/secure/contacts")
                        .header(
                                "Authorization",
                                TestJwt.user().perms("audience.contact.view").bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void anyListedPermissionIsEnough() throws Exception {
        mvc.perform(get("/api/v1/secure/campaign-send")
                        .header(
                                "Authorization",
                                TestJwt.user()
                                        .perms("campaign.campaign.schedule")
                                        .bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void classLevelPermissionApplies() throws Exception {
        mvc.perform(get("/api/v1/system-secure/config")
                        .header("Authorization", TestJwt.user().bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/system-secure/config")
                        .header(
                                "Authorization",
                                TestJwt.user().perms("system.config.configure").bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void ownScopeIsReadFromTheToken() throws Exception {
        mvc.perform(get("/api/v1/secure/me")
                        .header(
                                "Authorization",
                                TestJwt.user()
                                        .perms("campaign.campaign.view")
                                        .scopes("campaign.campaign.view@OWN")
                                        .bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ownOnly").value("true"));
        mvc.perform(get("/api/v1/secure/me")
                        .header(
                                "Authorization",
                                TestJwt.user().perms("campaign.campaign.view").bearer()))
                .andExpect(jsonPath("$.data.ownOnly").value("false"));
    }

    @Test
    void publicPathsAndHealthNeedNoToken() throws Exception {
        mvc.perform(get("/api/public/ping")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
