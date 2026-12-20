package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import com.mailpilot.platform.notification.application.EmailSender;
import com.mailpilot.platform.notification.application.NotificationViews.OutgoingEmail;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** platform-service against real PostgreSQL, with tokens from common-test's TestJwt. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_platform_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.platform.notifications.worker-enabled=false",
            "mailpilot.platform.audit.retention-enabled=false",
            "spring.flyway.clean-disabled=false",
            "mailpilot.platform.company-defaults.name=Acme Test",
        })
@AutoConfigureMockMvc
@Import({
    TestJwtConfiguration.class,
    PlatformIntegrationTest.CleanDatabase.class,
    PlatformIntegrationTest.RecordedEmails.class
})
public abstract class PlatformIntegrationTest {

    /** Empties the test database once per run, before the settings row is created. */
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

    /** Emails "sent" in tests: recorded, or refused while {@link RecordingEmailSender#failing} is set. */
    @TestConfiguration(proxyBeanMethods = false)
    static class RecordedEmails {
        @Bean
        @Primary
        RecordingEmailSender recordingEmailSender() {
            return new RecordingEmailSender();
        }
    }

    public static class RecordingEmailSender implements EmailSender {
        public final List<OutgoingEmail> sent = new CopyOnWriteArrayList<>();
        public volatile boolean failing;

        @Override
        public void send(OutgoingEmail email) {
            if (failing) {
                throw new IllegalStateException("SMTP server not reachable");
            }
            sent.add(email);
        }
    }

    private static Path storage;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) throws Exception {
        if (storage == null) {
            storage = Files.createTempDirectory("platform-test-storage");
        }
        registry.add("mailpilot.storage.root", () -> storage.toString());
        registry.add("mailpilot.storage.type", () -> "local");
    }

    protected static Path storageRoot() {
        return storage;
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected JdbcTemplate jdbc;

    protected JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() || !body.startsWith("{") ? null : json.readTree(body);
    }

    protected MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }
}
