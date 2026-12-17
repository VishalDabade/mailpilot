package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The service starts on a real PostgreSQL, migrates its tables and protects its endpoints. */
class IdentityServiceIntegrationTest extends IdentityIntegrationTest {

    @Test
    void flywayCreatesTheServiceTables() {
        assertThat(jdbc.queryForList(
                        "select table_name from information_schema.tables where table_schema = current_schema()",
                        String.class))
                .contains(
                        "identity_outbox_event",
                        "identity_processed_event",
                        "flyway_history_identity",
                        "identity_session",
                        "user_account",
                        "role",
                        "role_permission",
                        "user_role",
                        "user_invitation",
                        "password_reset",
                        "sign_in_event",
                        "oauth2_authorization");
    }

    @Test
    void pingNeedsAToken() throws Exception {
        mvc.perform(get("/api/v1/identity/ping"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
    }

    @Test
    void pingNeedsThePermission() throws Exception {
        mvc.perform(get("/api/v1/identity/ping")
                        .header("Authorization", bearer(UUID.randomUUID(), "audience.contact.view")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("PERMISSION_DENIED"));
    }

    @Test
    void pingAnswersInTheStandardEnvelope() throws Exception {
        mvc.perform(get("/api/v1/identity/ping")
                        .header("Authorization", bearer(UUID.randomUUID(), "system.monitoring.view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("identity-service"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void healthAndTheSignInPageArePublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/login")).andExpect(status().isOk());
        mvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value(ISSUER));
    }
}
