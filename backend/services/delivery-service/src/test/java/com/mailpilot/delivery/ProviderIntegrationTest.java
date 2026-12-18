package com.mailpilot.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import java.net.ServerSocket;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Email providers and test emails against real PostgreSQL and a fake SMTP server. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_delivery_test",
            "mailpilot.events.dispatcher-enabled=false",
            // the test database is shared with SendingIntegrationTest: no background sending to take its work
            "mailpilot.delivery.sending.enabled=false",
            "mailpilot.delivery.test-emails-per-hour=4",
            "mailpilot.delivery.smtp.connect-timeout=3s",
            "mailpilot.delivery.smtp.read-timeout=3s",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, ProviderIntegrationTest.CleanDatabase.class})
class ProviderIntegrationTest {

    private static final String BASE = "/api/v1/delivery/providers";
    private static final String TESTS = "/api/v1/delivery/test-emails";

    @TestConfiguration
    static class CleanDatabase {
        @Bean
        FlywayMigrationStrategy cleanThenMigrate() {
            return (Flyway flyway) -> {
                flyway.clean();
                flyway.migrate();
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private FakeSmtpServer smtp;

    private final String admin = TestJwt.user()
            .name("Ada Admin")
            .perms(
                    "deliverability.provider.view",
                    "deliverability.provider.create",
                    "deliverability.provider.update",
                    "deliverability.provider.delete",
                    "design.template.test")
            .bearer();

    @BeforeEach
    void start() throws Exception {
        smtp = new FakeSmtpServer("mailer", "s3cret-pass");
        jdbc.update("delete from test_email");
        jdbc.update("delete from email_provider");
    }

    @AfterEach
    void stop() throws Exception {
        smtp.close();
    }

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() ? null : json.readTree(body);
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder r, Object body)
            throws Exception {
        return r.header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private Map<String, Object> smtpProvider(String name, int port, String password) {
        Map<String, Object> p = new HashMap<>();
        p.put("name", name);
        p.put("kind", "SMTP");
        p.put("host", "127.0.0.1");
        p.put("port", port);
        p.put("security", "NONE");
        p.put("username", "mailer");
        p.put("password", password);
        p.put("perSecond", 5);
        return p;
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void providersAreSavedTestedAndKeptSafe() throws Exception {
        JsonNode created = call(as(admin, post(BASE), smtpProvider(" Office  SMTP ", smtp.port(), "s3cret-pass")), 201)
                .path("data");
        String id = created.path("id").asText();
        assertThat(created.path("name").asText()).isEqualTo("Office SMTP");
        assertThat(created.path("isDefault").asBoolean())
                .as("the first is the default")
                .isTrue();
        assertThat(created.path("hasPassword").asBoolean()).isTrue();
        assertThat(created.has("password")).isFalse();
        assertThat(created.toString()).doesNotContain("s3cret-pass");
        String stored = jdbc.queryForObject(
                "select password_enc from email_provider where id = cast(? as uuid)", String.class, id);
        assertThat(stored).startsWith("v1.").doesNotContain("s3cret");

        // a connection test signs in, and is kept without changing the version
        long version = created.path("version").asLong();
        JsonNode tested =
                call(as(admin, post(BASE + "/" + id + "/test"), Map.of()), 200).path("data");
        assertThat(tested.path("ok").asBoolean()).as(tested.toString()).isTrue();
        JsonNode after =
                call(get(BASE + "/" + id).header("Authorization", admin), 200).path("data");
        assertThat(after.path("lastTestOk").asBoolean()).isTrue();
        assertThat(after.path("version").asLong()).isEqualTo(version);

        // an empty password keeps the saved one; changing the limits keeps the test result
        Map<String, Object> edit = smtpProvider("Office SMTP", smtp.port(), "");
        edit.put("perHour", 1000);
        JsonNode edited = call(as(admin, put(BASE + "/" + id), Map.of("version", version, "provider", edit)), 200)
                .path("data");
        assertThat(edited.path("hasPassword").asBoolean()).isTrue();
        assertThat(edited.path("perHour").asInt()).isEqualTo(1000);
        assertThat(edited.path("lastTestOk").asBoolean()).isTrue();
        assertThat(code(call(as(admin, put(BASE + "/" + id), Map.of("version", version, "provider", edit)), 409)))
                .isEqualTo("VERSION_CONFLICT");

        // a wrong password: the test says so, and the earlier result is forgotten when it is saved
        JsonNode wrong = call(
                        as(
                                admin,
                                put(BASE + "/" + id),
                                Map.of(
                                        "version",
                                        edited.path("version").asLong(),
                                        "provider",
                                        smtpProvider("Office SMTP", smtp.port(), "nope"))),
                        200)
                .path("data");
        assertThat(wrong.path("lastTestOk").isNull()).isTrue();
        JsonNode refused =
                call(as(admin, post(BASE + "/" + id + "/test"), Map.of()), 200).path("data");
        assertThat(refused.path("ok").asBoolean()).isFalse();
        assertThat(refused.path("message").asText()).isEqualTo("The server refused the user name or password.");

        // nothing listens on this port
        int closed;
        try (ServerSocket s = new ServerSocket(0)) {
            closed = s.getLocalPort();
        }
        JsonNode nowhere = call(as(admin, post(BASE), smtpProvider("Nowhere", closed, "x")), 201)
                .path("data");
        assertThat(nowhere.path("isDefault").asBoolean()).isFalse();
        JsonNode down = call(as(admin, post(BASE + "/" + nowhere.path("id").asText() + "/test"), Map.of()), 200)
                .path("data");
        assertThat(down.path("message").asText()).startsWith("Could not connect to 127.0.0.1 on port " + closed);

        // checks of what is typed
        Map<String, Object> bad = smtpProvider("Office smtp", smtp.port(), "x");
        assertThat(code(call(as(admin, post(BASE), bad), 422))).isEqualTo("PROVIDER_NAME_TAKEN");
        bad.put("name", "Bad");
        bad.put("host", "smtp.example.com/x");
        assertThat(code(call(as(admin, post(BASE), bad), 422))).isEqualTo("INVALID_HOST");
        bad.put("host", "smtp.example.com");
        bad.put("port", 70000);
        assertThat(code(call(as(admin, post(BASE), bad), 422))).isEqualTo("INVALID_PORT");
        bad.put("port", 587);
        bad.put("security", "MAYBE");
        assertThat(code(call(as(admin, post(BASE), bad), 422))).isEqualTo("INVALID_SECURITY");

        // Amazon SES: the host follows from the region
        Map<String, Object> ses = new HashMap<>(Map.of("name", "SES", "kind", "AMAZON_SES", "region", "mars-1"));
        ses.put("username", "AKIAEXAMPLE");
        ses.put("password", "ses-pass");
        assertThat(code(call(as(admin, post(BASE), ses), 422))).isEqualTo("INVALID_REGION");
        ses.put("region", "eu-west-1");
        ses.remove("password");
        assertThat(code(call(as(admin, post(BASE), ses), 422))).isEqualTo("PASSWORD_REQUIRED");
        ses.put("password", "ses-pass");
        JsonNode sesView = call(as(admin, post(BASE), ses), 201).path("data");
        assertThat(sesView.path("host").asText()).isEqualTo("email-smtp.eu-west-1.amazonaws.com");
        assertThat(sesView.path("port").asInt()).isEqualTo(587);
        assertThat(sesView.path("security").asText()).isEqualTo("STARTTLS");

        // the default: one at a time, never off, deleted last
        String sesId = sesView.path("id").asText();
        assertThat(code(call(as(admin, put(BASE + "/" + id + "/enabled"), Map.of("enabled", false)), 422)))
                .isEqualTo("DEFAULT_PROVIDER");
        assertThat(code(call(delete(BASE + "/" + id).header("Authorization", admin), 422)))
                .isEqualTo("DEFAULT_PROVIDER");
        call(as(admin, put(BASE + "/" + sesId + "/enabled"), Map.of("enabled", false)), 200);
        assertThat(code(call(as(admin, post(BASE + "/" + sesId + "/default"), Map.of()), 422)))
                .isEqualTo("PROVIDER_OFF");
        call(as(admin, put(BASE + "/" + sesId + "/enabled"), Map.of("enabled", true)), 200);
        assertThat(call(as(admin, post(BASE + "/" + sesId + "/default"), Map.of()), 200)
                        .path("data")
                        .path("isDefault")
                        .asBoolean())
                .isTrue();
        JsonNode list = call(get(BASE).header("Authorization", admin), 200).path("data");
        assertThat(list.size()).isEqualTo(3);
        assertThat(list.findValues("isDefault").stream()
                        .filter(JsonNode::asBoolean)
                        .count())
                .isEqualTo(1);
        call(delete(BASE + "/" + id).header("Authorization", admin), 204);

        // permissions
        String viewer = TestJwt.user().perms("deliverability.provider.view").bearer();
        assertThat(call(get(BASE).header("Authorization", viewer), 200)
                        .path("data")
                        .size())
                .isEqualTo(2);
        call(as(viewer, post(BASE), smtpProvider("Mine", smtp.port(), "x")), 403);
        call(as(viewer, post(BASE + "/" + sesId + "/test"), Map.of()), 403);
        call(get(BASE), 401);
    }

    @Test
    void testEmailsAreSentThroughTheDefaultProvider() throws Exception {
        Map<String, Object> email = new HashMap<>();
        email.put("fromEmail", "news@acme.example");
        email.put("fromName", "Acme News");
        email.put("to", List.of("me@acme.example", " ME@acme.example ", "you@acme.example"));
        email.put("subject", "Winter sale");
        email.put("html", "<html><head><style>p{color:red}</style></head><body><p>Hello&nbsp;there</p></body></html>");
        assertThat(code(call(as(admin, post(TESTS), email), 422))).isEqualTo("NO_PROVIDER");

        call(as(admin, post(BASE), smtpProvider("Office", smtp.port(), "s3cret-pass")), 201);
        JsonNode sent = call(as(admin, post(TESTS), email), 200).path("data");
        assertThat(sent.path("providerName").asText()).isEqualTo("Office");
        assertThat(sent.path("to").size()).as("the same address once").isEqualTo(2);
        assertThat(smtp.received).hasSize(1);
        FakeSmtpServer.Received got = smtp.received.get(0);
        assertThat(got.from()).isEqualTo("<news@acme.example>");
        assertThat(got.to()).containsExactly("<me@acme.example>", "<you@acme.example>");
        assertThat(got.data())
                .contains("Subject: [Test] Winter sale")
                .contains("From: Acme News <news@acme.example>")
                .contains("multipart/alternative")
                .contains("text/html")
                .contains("Hello there");

        // what is checked before sending
        email.put("to", List.of("not an address"));
        assertThat(code(call(as(admin, post(TESTS), email), 422))).isEqualTo("INVALID_EMAIL");
        email.put("to", List.of("a@x.io", "b@x.io", "c@x.io", "d@x.io", "e@x.io", "f@x.io"));
        assertThat(code(call(as(admin, post(TESTS), email), 422))).isEqualTo("TOO_MANY_RECIPIENTS");
        email.put("to", List.of("me@acme.example"));
        email.put("html", "<p>x</p><script>alert(1)</script>");
        assertThat(code(call(as(admin, post(TESTS), email), 422))).isEqualTo("SCRIPT_NOT_ALLOWED");

        // the server refuses an address: recorded, and said plainly
        email.put("html", "<p>Hi</p>");
        email.put("to", List.of("reject@acme.example"));
        JsonNode refused = call(as(admin, post(TESTS), email), 422);
        assertThat(code(refused)).isEqualTo("SEND_FAILED");
        assertThat(refused.path("error").path("message").asText())
                .contains("reject@acme.example")
                .contains("No such user here");
        assertThat(jdbc.queryForObject("select count(*) from test_email where not ok", Integer.class))
                .isEqualTo(1);

        // at most four an hour in this test (sent and failed both count)
        email.put("to", List.of("me@acme.example"));
        call(as(admin, post(TESTS), email), 200);
        call(as(admin, post(TESTS), email), 200);
        assertThat(code(call(as(admin, post(TESTS), email), 422))).isEqualTo("TOO_MANY_TEST_EMAILS");

        String noTest = TestJwt.user().perms("deliverability.provider.view").bearer();
        call(as(noTest, post(TESTS), email), 403);
    }
}
