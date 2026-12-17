package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.test.security.TestJwt;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The company's own email settings (Company Settings): saved, tested, and passed on to identity-service. */
class CompanyEmailIntegrationTest extends PlatformIntegrationTest {

    private static final String URL = "/api/v1/platform/company/email";

    private final String admin = TestJwt.user()
            .name("Asha Admin")
            .email("asha@acme.example")
            .perms("settings.company.view", "settings.company.update")
            .bearer();

    @BeforeEach
    void noSettings() {
        jdbc.update("delete from company_email");
        jdbc.update("delete from platform_outbox_event where event_type = 'platform.company-email.changed.v1'");
    }

    private JsonNode current() throws Exception {
        return call(get(URL).header("Authorization", admin), 200).path("data");
    }

    private Map<String, Object> body(long version, boolean enabled, int port, String password) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("version", version);
        b.put("enabled", enabled);
        b.put("fromEmail", "hr@acme.example");
        b.put("fromName", "Acme HR");
        b.put("replyTo", "people@acme.example");
        b.put("host", "127.0.0.1");
        b.put("port", port);
        b.put("security", "NONE");
        b.put("username", "hr");
        b.put("password", password);
        return b;
    }

    @Test
    void savedSettingsKeepThePasswordSecretAndArePassedOn() throws Exception {
        JsonNode empty = current();
        assertThat(empty.path("enabled").asBoolean()).isFalse();
        assertThat(empty.path("hasPassword").asBoolean()).isFalse();

        Map<String, Object> incomplete = body(0, true, 587, "");
        incomplete.put("host", "");
        assertThat(call(withJson(put(URL), incomplete).header("Authorization", admin), 422)
                        .toString())
                .contains("HOST_REQUIRED");

        JsonNode saved = call(
                        withJson(put(URL), body(0, true, 587, "s3cret-pass")).header("Authorization", admin), 200)
                .path("data");
        assertThat(saved.path("enabled").asBoolean()).isTrue();
        assertThat(saved.path("fromEmail").asText()).isEqualTo("hr@acme.example");
        assertThat(saved.path("hasPassword").asBoolean()).isTrue();
        assertThat(saved.toString()).doesNotContain("s3cret-pass");
        assertThat(jdbc.queryForObject("select password_enc from company_email", String.class))
                .isNotBlank()
                .doesNotContain("s3cret-pass");
        assertThat(jdbc.queryForList(
                        "select payload::text from platform_outbox_event"
                                + " where event_type = 'platform.company-email.changed.v1'",
                        String.class))
                .as("identity-service is told, the password still encrypted")
                .singleElement()
                .asString()
                .contains("hr@acme.example", "passwordEnc")
                .doesNotContain("s3cret-pass");

        long version = saved.path("version").asLong();
        JsonNode kept = call(withJson(put(URL), body(version, true, 2525, "")).header("Authorization", admin), 200)
                .path("data");
        assertThat(kept.path("hasPassword").asBoolean())
                .as("empty keeps the saved password")
                .isTrue();
        assertThat(kept.path("port").asInt()).isEqualTo(2525);

        call(withJson(put(URL), body(version, true, 587, "")).header("Authorization", admin), 409);
    }

    @Test
    void aTestEmailGoesToTheSignedInPersonThroughTheCompanyServer() throws Exception {
        try (FakeSmtpServer smtp = new FakeSmtpServer("hr", "s3cret-pass")) {
            call(withJson(put(URL), body(0, false, smtp.port(), "s3cret-pass")).header("Authorization", admin), 200);

            JsonNode tested = call(post(URL + "/test").header("Authorization", admin), 200)
                    .path("data");

            assertThat(tested.path("lastTestOk").asBoolean()).isTrue();
            assertThat(tested.path("lastTestMessage").asText()).contains("asha@acme.example");
            assertThat(smtp.received).singleElement().satisfies(m -> {
                assertThat(m.from()).contains("hr@acme.example");
                assertThat(m.to()).singleElement().asString().contains("asha@acme.example");
            });
        }
    }

    @Test
    void aFailedTestIsKeptWithTheReason() throws Exception {
        call(withJson(put(URL), body(0, false, 1, "x")).header("Authorization", admin), 200);

        JsonNode tested =
                call(post(URL + "/test").header("Authorization", admin), 200).path("data");

        assertThat(tested.path("lastTestOk").asBoolean()).isFalse();
        assertThat(tested.path("lastTestMessage").asText()).isNotBlank();
    }

    @Test
    void viewersCannotChangeIt() throws Exception {
        String viewer = TestJwt.user().perms("settings.company.view").bearer();
        call(get(URL).header("Authorization", viewer), 200);
        call(withJson(put(URL), body(0, false, 587, "")).header("Authorization", viewer), 403);
        call(post(URL + "/test").header("Authorization", viewer), 403);
    }
}
