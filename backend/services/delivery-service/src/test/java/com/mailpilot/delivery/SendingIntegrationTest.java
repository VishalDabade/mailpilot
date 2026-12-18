package com.mailpilot.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import com.mailpilot.delivery.sending.application.SendingEvents;
import com.mailpilot.delivery.sending.application.SendingService;
import com.mailpilot.delivery.sending.application.SendingWorker;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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

/** The sending engine against real PostgreSQL and a fake SMTP server: set-up events, batches, retries, log. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_delivery_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.delivery.domain-recheck-enabled=false",
            "mailpilot.delivery.sending.enabled=false",
            "mailpilot.delivery.sending.retry-delays=0s,0s",
            "mailpilot.delivery.sending.unsubscribe-base-url=https://mail.example",
            "mailpilot.unsubscribe.secret=test-unsubscribe-secret",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, SendingIntegrationTest.CleanDatabase.class})
class SendingIntegrationTest {

    private static final String UNSUBSCRIBE = "<a href=\"{{unsubscribe_url}}\">Unsubscribe</a>";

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

    @Autowired
    private SendingService sending;

    @Autowired
    private SendingWorker worker;

    private FakeSmtpServer smtp;

    private final String admin = TestJwt.user()
            .name("Ada Admin")
            .perms("deliverability.provider.create", "deliverability.sender.create", "campaign.campaign.view")
            .bearer();

    @BeforeEach
    void clean() throws Exception {
        smtp = new FakeSmtpServer("mailer", "pw");
        jdbc.update("delete from send_message");
        jdbc.update("delete from send_job");
        jdbc.update("delete from test_email");
        jdbc.update("delete from sender");
        jdbc.update("delete from sending_domain");
        jdbc.update("delete from delivery_setting");
        jdbc.update("delete from email_provider");
        jdbc.update("delete from delivery_outbox_event");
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

    private JsonNode as(MockHttpServletRequestBuilder r, Object body, int status) throws Exception {
        return call(
                r.header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)),
                status);
    }

    private UUID setUp(Integer perSecond) throws Exception {
        Map<String, Object> provider = new HashMap<>(Map.of(
                "name", "Office",
                "kind", "SMTP",
                "host", "127.0.0.1",
                "port", smtp.port(),
                "security", "NONE",
                "username", "mailer",
                "password", "pw"));
        if (perSecond != null) {
            provider.put("perSecond", perSecond);
        }
        as(post("/api/v1/delivery/providers"), provider, 201);
        return UUID.fromString(
                as(post("/api/v1/delivery/senders"), Map.of("email", "news@shop.example", "name", "Shop News"), 201)
                        .path("data")
                        .path("id")
                        .asText());
    }

    private static SendingEvents.Recipient contact(String email, String firstName) {
        return new SendingEvents.Recipient(
                UUID.randomUUID(), email, firstName, null, null, null, null, null, Map.of(), List.of(), List.of());
    }

    private String status(String email) {
        return jdbc.queryForObject("select status from send_message where email = ?", String.class, email);
    }

    private List<JsonNode> progress() throws Exception {
        List<String> rows = jdbc.queryForList(
                "select payload::text from delivery_outbox_event where event_type = ? order by occurred_at, id",
                String.class,
                SendingEvents.PROGRESSED);
        List<JsonNode> out = new java.util.ArrayList<>();
        for (String r : rows) {
            out.add(json.readTree(r));
        }
        return out;
    }

    @Test
    void campaignsAreSentPersonalizedWithRetriesAndALog() throws Exception {
        UUID sender = setUp(null);
        UUID sendId = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();

        // events may come before the request: they are tried again later
        assertThatThrownBy(() -> sending.emailReady(new SendingEvents.EmailReady(sendId, campaignId, true, "<p>x</p>")))
                .isInstanceOf(IllegalStateException.class);

        sending.requested(new SendingEvents.SendRequested(
                sendId,
                campaignId,
                "Winter sale",
                UUID.randomUUID(),
                sender,
                "Shop News",
                "news@shop.example",
                null,
                "Hi {{first_name | \"there\"}}, 25% off",
                "Ends Sunday"));
        sending.emailReady(new SendingEvents.EmailReady(
                sendId,
                campaignId,
                true,
                "<html><body><p>Hello {{first_name | \"there\"}}</p>" + UNSUBSCRIBE + "</body></html>"));
        sending.recipients(new SendingEvents.Recipients(
                sendId,
                campaignId,
                1,
                false,
                0,
                null,
                List.of(
                        contact("ana@example.com", "Ana"),
                        contact("reject@example.com", null),
                        contact("later@example.com", "Lee"))));
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, sendId))
                .as("not ready until the last batch")
                .isEqualTo("WAITING");
        sending.recipients(new SendingEvents.Recipients(sendId, campaignId, 2, true, 3, null, List.of()));
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, sendId))
                .isEqualTo("READY");

        // one batch: accepted, refused at once, refused for now
        assertThat(worker.tick()).isEqualTo(3);
        assertThat(status("ana@example.com")).isEqualTo("SENT");
        assertThat(status("reject@example.com")).isEqualTo("BOUNCED");
        assertThat(status("later@example.com")).isEqualTo("DEFERRED");
        assertThat(smtp.received).hasSize(1);
        String data = smtp.received.get(0).data();
        assertThat(data)
                .contains("Subject: Hi Ana, 25% off")
                .contains("From: Shop News <news@shop.example>")
                .contains("List-Unsubscribe-Post: List-Unsubscribe=One-Click")
                .contains("X-MailPilot-Campaign: " + campaignId)
                .contains("Hello Ana")
                .contains("Ends Sunday");
        Matcher link = Pattern.compile("List-Unsubscribe: <https://mail\\.example/unsubscribe/([A-Za-z0-9_.-]+)>")
                .matcher(data);
        assertThat(link.find()).isTrue();
        UUID ana =
                jdbc.queryForObject("select contact_id from send_message where email = 'ana@example.com'", UUID.class);
        assertThat(new UnsubscribeTokens("test-unsubscribe-secret").read(link.group(1)))
                .contains(new UnsubscribeTokens.Unsubscribe(ana, campaignId));
        assertThat(progress())
                .first()
                .satisfies(p -> assertThat(p.path("status").asText()).isEqualTo("SENDING"));

        // the busy mailbox is tried again after the retry delays, then given up
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(status("later@example.com")).isEqualTo("DEFERRED");
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(status("later@example.com")).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject(
                        "select attempts from send_message where email = 'later@example.com'", Integer.class))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, sendId))
                .isEqualTo("SENT");
        JsonNode last = progress().get(progress().size() - 1);
        assertThat(last.path("status").asText()).isEqualTo("SENT");
        assertThat(last.path("total").asInt()).isEqualTo(3);
        assertThat(last.path("sent").asInt()).isEqualTo(1);
        assertThat(last.path("failed").asInt()).isEqualTo(2);
        assertThat(worker.tick()).as("nothing left").isZero();

        // what the campaign page shows
        JsonNode send = call(
                        get("/api/v1/delivery/campaigns/" + campaignId + "/send")
                                .header("Authorization", admin),
                        200)
                .path("data");
        assertThat(send.path("status").asText()).isEqualTo("SENT");
        assertThat(send.path("sent").asLong()).isEqualTo(1);
        assertThat(send.path("bounced").asLong()).isEqualTo(1);
        assertThat(send.path("failed").asLong()).isEqualTo(1);
        assertThat(send.path("providerName").asText()).isEqualTo("Office");
        JsonNode bounced = call(
                        get("/api/v1/delivery/campaigns/" + campaignId + "/messages?status=bounced")
                                .header("Authorization", admin),
                        200)
                .path("data");
        assertThat(bounced.size()).isEqualTo(1);
        assertThat(bounced.path(0).path("lastError").asText()).contains("No such user here");
        assertThat(call(
                                get("/api/v1/delivery/campaigns/" + campaignId + "/messages?q=ANA")
                                        .header("Authorization", admin),
                                200)
                        .path("data")
                        .path(0)
                        .path("reply")
                        .asText())
                .startsWith("250");
        String own = TestJwt.user()
                .perms("campaign.campaign.view")
                .scopes("campaign.campaign.view@OWN")
                .bearer();
        call(get("/api/v1/delivery/campaigns/" + campaignId + "/send").header("Authorization", own), 404);
        call(get("/api/v1/delivery/campaigns/" + UUID.randomUUID() + "/send").header("Authorization", admin), 404);
    }

    @Test
    void sendsFailWithAReasonAndKeepToTheProvidersLimits() throws Exception {
        UUID sender = setUp(1);
        UUID noLink = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                noLink, campaignId, "No link", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.emailReady(new SendingEvents.EmailReady(noLink, campaignId, true, "<p>No way out</p>"));
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, noLink))
                .isEqualTo("FAILED");
        assertThat(progress().get(0).path("reason").asText()).contains("no unsubscribe link");

        // nobody to send to
        UUID nobody = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                nobody, campaignId, "Nobody", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.recipients(new SendingEvents.Recipients(nobody, campaignId, 1, true, 0, null, List.of()));
        assertThat(jdbc.queryForObject("select failure_reason from send_job where id = ?", String.class, nobody))
                .startsWith("No one receives this campaign");

        // one email a second: one per batch
        UUID limited = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                limited, campaignId, "Limited", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.emailReady(new SendingEvents.EmailReady(limited, campaignId, true, "<p>Hi</p>" + UNSUBSCRIBE));
        sending.recipients(new SendingEvents.Recipients(
                limited,
                campaignId,
                1,
                true,
                2,
                null,
                List.of(contact("a@example.com", "A"), contact("b@example.com", "B"))));
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(worker.tick()).as("the second waits for the next second").isZero();
        Thread.sleep(1500); // past the one-second window, with room for a busy machine
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, limited))
                .isEqualTo("SENT");
    }

    @Test
    void sendsCanBePausedResumedAndCancelled() throws Exception {
        UUID sender = setUp(null);
        UUID campaignId = UUID.randomUUID();
        UUID paused = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                paused, campaignId, "Paused", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.emailReady(new SendingEvents.EmailReady(paused, campaignId, true, "<p>Hi</p>" + UNSUBSCRIBE));
        sending.recipients(new SendingEvents.Recipients(
                paused, campaignId, 1, true, 1, null, List.of(contact("p@example.com", "P"))));
        sending.control(new SendingEvents.Control(paused, campaignId, "PAUSE", "Mia"));
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, paused))
                .isEqualTo("PAUSED");
        assertThat(worker.tick()).as("a paused send waits").isZero();
        assertThat(status("p@example.com")).isEqualTo("QUEUED");
        assertThat(progress().get(progress().size() - 1).path("status").asText())
                .isEqualTo("PAUSED");
        sending.control(new SendingEvents.Control(paused, campaignId, "RESUME", "Mia"));
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(status("p@example.com")).isEqualTo("SENT");

        UUID cancelled = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                cancelled, campaignId, "Cancelled", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.emailReady(new SendingEvents.EmailReady(cancelled, campaignId, true, "<p>Hi</p>" + UNSUBSCRIBE));
        sending.recipients(new SendingEvents.Recipients(
                cancelled,
                campaignId,
                1,
                true,
                2,
                null,
                List.of(contact("c1@example.com", "A"), contact("c2@example.com", "B"))));
        sending.control(new SendingEvents.Control(cancelled, campaignId, "CANCEL", "Mia"));
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, cancelled))
                .isEqualTo("CANCELLED");
        assertThat(status("c1@example.com")).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject(
                        "select last_error from send_message where email = 'c2@example.com'", String.class))
                .isEqualTo("Not sent: the campaign was cancelled by Mia");
        JsonNode last = progress().get(progress().size() - 1);
        assertThat(last.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(last.path("reason").asText()).isEqualTo("Cancelled by Mia");
        assertThat(worker.tick()).isZero();
        assertThat(smtp.received).hasSize(1);
        assertThat(call(
                                get("/api/v1/delivery/campaigns/" + campaignId + "/send")
                                        .header("Authorization", admin),
                                200)
                        .path("data")
                        .path("cancelled")
                        .asLong())
                .isEqualTo(2);
    }

    @Test
    void aSendWaitingToRetryDoesNotHoldUpOthersAndSendsFollowTheDefaultProvider() throws Exception {
        UUID sender = setUp(null);
        UUID campaignId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                first, campaignId, "First", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.emailReady(new SendingEvents.EmailReady(first, campaignId, true, "<p>Hi</p>" + UNSUBSCRIBE));
        sending.recipients(new SendingEvents.Recipients(
                first, campaignId, 1, true, 1, null, List.of(contact("later@example.com", "L"))));
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(status("later@example.com")).isEqualTo("DEFERRED");
        // its next try is an hour away
        jdbc.update(
                "update send_message set next_attempt_at = now() + interval '1 hour' where email = 'later@example.com'");
        assertThat(worker.tick()).as("it only steps aside").isZero();

        // a newer send goes on meanwhile, through the provider that is the default now
        String backup = as(
                        post("/api/v1/delivery/providers"),
                        Map.of(
                                "name", "Backup",
                                "kind", "SMTP",
                                "host", "127.0.0.1",
                                "port", smtp.port(),
                                "security", "NONE",
                                "username", "mailer",
                                "password", "pw"),
                        201)
                .path("data")
                .path("id")
                .asText();
        jdbc.update("update email_provider set is_default = false");
        jdbc.update("update email_provider set is_default = true where id = cast(? as uuid)", backup);
        UUID second = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                second, campaignId, "Second", null, sender, "Shop", "news@shop.example", null, "Hi", null));
        sending.emailReady(new SendingEvents.EmailReady(second, campaignId, true, "<p>Hi</p>" + UNSUBSCRIBE));
        sending.recipients(new SendingEvents.Recipients(
                second, campaignId, 1, true, 1, null, List.of(contact("now@example.com", "N"))));
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(status("now@example.com")).isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, second))
                .isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select provider_id::text from send_job where id = ?", String.class, second))
                .isEqualTo(backup);
        // the first comes back when its retry is due, through the new default too
        jdbc.update(
                "update send_message set next_attempt_at = now() - interval '1 second' where email = 'later@example.com'");
        jdbc.update("update send_job set locked_until = null where id = ?", first);
        assertThat(worker.tick()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select provider_id::text from send_job where id = ?", String.class, first))
                .isEqualTo(backup);
    }
}
