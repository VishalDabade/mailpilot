package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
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

/** audience-service against real PostgreSQL, with tokens from common-test's TestJwt. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_audience_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.audience.purge-enabled=false",
            "mailpilot.audience.import-worker-enabled=false",
            "mailpilot.audience.export-worker-enabled=false",
            "mailpilot.audience.bulk-worker-enabled=false",
            "mailpilot.audience.suppression-worker-enabled=false",
            "mailpilot.storage.root=target/test-storage",
            "mailpilot.storage.type=local",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, AudienceIntegrationTest.CleanDatabase.class})
public abstract class AudienceIntegrationTest {

    static final List<String> CONTACT_PERMS = List.of(
            "audience.contact.view", "audience.contact.create", "audience.contact.update", "audience.contact.delete");

    /** Empties the test database once per run. */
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

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected JdbcTemplate jdbc;

    /** Someone who may do everything with contacts (imports and exports too), fields, tags, lists and groups. */
    protected final TestJwt.Builder manager = TestJwt.user()
            .name("Mia Manager")
            .perms(
                    "audience.contact.view",
                    "audience.contact.create",
                    "audience.contact.update",
                    "audience.contact.delete",
                    "audience.contact.import",
                    "audience.contact.export",
                    "audience.contact.bulk_update",
                    "audience.contact.assign",
                    "audience.field.view",
                    "audience.field.create",
                    "audience.field.update",
                    "audience.field.delete",
                    "audience.tag.view",
                    "audience.tag.create",
                    "audience.tag.update",
                    "audience.tag.delete",
                    "audience.list.view",
                    "audience.list.create",
                    "audience.list.update",
                    "audience.list.delete",
                    "audience.group.view",
                    "audience.group.create",
                    "audience.group.update",
                    "audience.group.delete",
                    "deliverability.suppression.view",
                    "deliverability.suppression.create",
                    "deliverability.suppression.delete",
                    "deliverability.suppression.import",
                    "deliverability.suppression.export",
                    "audience.segment.view",
                    "audience.segment.create",
                    "audience.segment.update",
                    "audience.segment.delete");

    protected String token() {
        return manager.bearer();
    }

    /** A unique address, so test runs and tests never collide. */
    protected static String email(String who) {
        return who + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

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

    /**
     * A contact body with the given attributes; subscribed with consent unless the map says otherwise. The
     * first name, required by default, is "Pat" unless the map has one.
     */
    protected static Map<String, Object> newContact(Map<String, Object> contact) {
        Map<String, Object> c = new java.util.HashMap<>(contact);
        c.putIfAbsent("firstName", "Pat");
        return Map.of("contact", c, "status", "SUBSCRIBED", "consent", true);
    }
}
