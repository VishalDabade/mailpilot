package com.mailpilot.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import com.mailpilot.delivery.bounce.application.MailboxReader;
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
            "mailpilot.delivery.bounces.enabled=false",
            "mailpilot.delivery.sending.retry-delays=0s,0s",
            "mailpilot.delivery.sending.unsubscribe-base-url=https://mail.example",
            "mailpilot.unsubscribe.secret=test-unsubscribe-secret",
            "mailpilot.delivery.tracking.base-url=https://track.example",
            "mailpilot.delivery.tracking.secret=test-tracking-secret-123",
            "mailpilot.delivery.tracking.machine-window=0s",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, SendingIntegrationTest.CleanDatabase.class})
class SendingIntegrationTest {

    private static final String UNSUBSCRIBE = "<a href=\"{{unsubscribe_url}}\">Unsubscribe</a>";

    /** What the fake bounce mailbox holds: the test puts reports in it. */
    static final List<byte[]> INBOX = new java.util.concurrent.CopyOnWriteArrayList<>();

    @TestConfiguration
    static class CleanDatabase {
        @Bean
        @org.springframework.context.annotation.Primary
        MailboxReader fakeMailbox() {
            return (settings, validity, lastUid, max, firstDays) -> {
                List<MailboxReader.Fetched> emails = new java.util.ArrayList<>();
                for (int i = 0; i < INBOX.size(); i++) {
                    emails.add(new MailboxReader.Fetched(i + 1, INBOX.get(i), java.time.Instant.now()));
                }
                // always everything: a report read twice must be counted once
                return new MailboxReader.Batch(1, INBOX.size(), emails, false);
            };
        }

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
        INBOX.clear();
        jdbc.update("delete from campaign_unsubscribe");
        jdbc.update("delete from bounce_event");
        jdbc.update("delete from bounce_mailbox");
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
                "Ends Sunday",
                false,
                false));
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
                noLink,
                campaignId,
                "No link",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
        sending.emailReady(new SendingEvents.EmailReady(noLink, campaignId, true, "<p>No way out</p>"));
        assertThat(jdbc.queryForObject("select status from send_job where id = ?", String.class, noLink))
                .isEqualTo("FAILED");
        assertThat(progress().get(0).path("reason").asText()).contains("no unsubscribe link");

        // nobody to send to
        UUID nobody = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                nobody,
                campaignId,
                "Nobody",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
        sending.recipients(new SendingEvents.Recipients(nobody, campaignId, 1, true, 0, null, List.of()));
        assertThat(jdbc.queryForObject("select failure_reason from send_job where id = ?", String.class, nobody))
                .startsWith("No one receives this campaign");

        // one email a second: one per batch
        UUID limited = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                limited,
                campaignId,
                "Limited",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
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
                paused,
                campaignId,
                "Paused",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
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
                cancelled,
                campaignId,
                "Cancelled",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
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
                first, campaignId, "First", null, sender, "Shop", "news@shop.example", null, "Hi", null, false, false));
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
                second,
                campaignId,
                "Second",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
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

    @Autowired
    private com.mailpilot.delivery.bounce.application.BounceService bounces;

    private List<JsonNode> suppressions() throws Exception {
        List<String> rows = jdbc.queryForList(
                "select payload::text from delivery_outbox_event where event_type = ? order by occurred_at, id",
                String.class,
                "delivery.address.suppress-requested.v1");
        List<JsonNode> out = new java.util.ArrayList<>();
        for (String r : rows) {
            out.add(json.readTree(r));
        }
        return out;
    }

    private UUID messageTo(String email) {
        return jdbc.queryForObject("select id from send_message where email = ?", UUID.class, email);
    }

    @Test
    void bouncesAndComplaintsAreRecordedAndTheAddressesSuppressed() throws Exception {
        UUID sender = setUp(null);
        UUID sendId = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                sendId,
                campaignId,
                "Winter sale",
                null,
                sender,
                "Shop",
                "news@shop.example",
                null,
                "Hi",
                null,
                false,
                false));
        sending.emailReady(new SendingEvents.EmailReady(sendId, campaignId, true, "<p>Hi</p>" + UNSUBSCRIBE));
        sending.recipients(new SendingEvents.Recipients(
                sendId,
                campaignId,
                1,
                true,
                3,
                null,
                List.of(
                        contact("ann@example.org", "Ann"),
                        contact("bob@example.net", "Bob"),
                        contact("reject@acme.example", "Rex"))));
        assertThat(worker.tick()).isEqualTo(3);

        // refused while sending: a hard bounce, suppressed at once
        assertThat(status("reject@acme.example")).isEqualTo("BOUNCED");
        Map<String, Object> smtpBounce = jdbc.queryForMap(
                "select kind, source, suppressed, from_domain, campaign_id from bounce_event where email = ?",
                "reject@acme.example");
        assertThat(smtpBounce)
                .containsEntry("kind", "HARD")
                .containsEntry("source", "SMTP")
                .containsEntry("suppressed", true)
                .containsEntry("from_domain", "shop.example")
                .containsEntry("campaign_id", campaignId);
        assertThat(suppressions()).hasSize(1);
        assertThat(suppressions().get(0).path("email").asText()).isEqualTo("reject@acme.example");
        assertThat(suppressions().get(0).path("reason").asText()).isEqualTo("HARD_BOUNCE");

        // a bounce report and a complaint arrive in the bounce mailbox
        INBOX.add(com.mailpilot.delivery.bounce.application.ReportParserTest.dsn(
                        "failed", "5.1.1", "550 5.1.1 The email account that you tried to reach does not exist.")
                .replace(
                        com.mailpilot.delivery.bounce.application.ReportParserTest.OURS.toString(),
                        messageTo("ann@example.org").toString())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        INBOX.add(String.join(
                        "\r\n",
                        "From: fbl@isp.example",
                        "Subject: Abuse report",
                        "Message-ID: <arf-1@isp.example>",
                        "MIME-Version: 1.0",
                        "Content-Type: multipart/report; report-type=feedback-report; boundary=\"b\"",
                        "",
                        "--b",
                        "Content-Type: message/feedback-report",
                        "",
                        "Feedback-Type: abuse",
                        "Version: 1",
                        "",
                        "--b",
                        "Content-Type: text/rfc822-headers",
                        "",
                        "To: bob@example.net",
                        "X-MailPilot-Message: " + messageTo("bob@example.net"),
                        "",
                        "--b--",
                        "")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        INBOX.add("From: dan@example.com\r\nSubject: Thanks\r\n\r\nSee you!\r\n"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        String boss = TestJwt.user()
                .name("Ada Admin")
                .perms(
                        "deliverability.provider.view",
                        "deliverability.provider.create",
                        "deliverability.provider.update",
                        "deliverability.provider.delete",
                        "deliverability.domain.view")
                .bearer();
        JsonNode box = call(
                        post("/api/v1/delivery/bounce-mailboxes")
                                .header("Authorization", boss)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of(
                                        "name", "Shop bounces",
                                        "host", "imap.shop.example",
                                        "port", 993,
                                        "security", "SSL",
                                        "username", "news@shop.example",
                                        "password", "secret-pw"))),
                        201)
                .path("data");
        assertThat(box.path("hasPassword").asBoolean()).isTrue();
        assertThat(box.toString()).doesNotContain("secret-pw");
        String boxId = box.path("id").asText();

        JsonNode read = call(
                        post("/api/v1/delivery/bounce-mailboxes/" + boxId + "/read")
                                .header("Authorization", boss),
                        200)
                .path("data");
        assertThat(read.path("ok").asBoolean()).as(read.toString()).isTrue();
        assertThat(read.path("emailsRead").asInt()).isEqualTo(3);
        assertThat(read.path("reportsFound").asInt()).isEqualTo(2);
        assertThat(read.path("mailbox").path("reportsFound").asInt()).isEqualTo(2);
        assertThat(status("ann@example.org")).isEqualTo("BOUNCED");
        assertThat(status("bob@example.net")).isEqualTo("COMPLAINED");
        assertThat(suppressions())
                .extracting(
                        n -> n.path("email").asText() + " " + n.path("reason").asText())
                .containsExactly(
                        "reject@acme.example HARD_BOUNCE", "ann@example.org HARD_BOUNCE", "bob@example.net COMPLAINT");

        // read again: nothing is counted twice
        read = call(post("/api/v1/delivery/bounce-mailboxes/" + boxId + "/read").header("Authorization", boss), 200)
                .path("data");
        assertThat(read.path("reportsFound").asInt()).isZero();
        assertThat(suppressions()).hasSize(3);

        // soft bounces: suppressed after 3 on different sends within 30 days
        for (int i = 1; i <= 3; i++) {
            bounces.fromReport(
                    UUID.fromString(boxId),
                    100 + i,
                    new com.mailpilot.delivery.bounce.application.ReportParser.Report(
                            com.mailpilot.delivery.bounce.application.ReportParser.Type.BOUNCE,
                            "<soft-" + i + "@mx.example>",
                            List.of(new com.mailpilot.delivery.bounce.application.ReportParser.Recipient(
                                    "carl@example.com",
                                    "4.2.2",
                                    "452 4.2.2 Mailbox full",
                                    com.mailpilot.delivery.bounce.domain.BounceKind.SOFT)),
                            null),
                    java.time.Instant.now());
            assertThat(suppressions()).hasSize(i < 3 ? 3 : 4);
        }

        // the pages: the latest bounces and each From domain's rates
        JsonNode hard = call(get("/api/v1/delivery/bounces?kind=hard").header("Authorization", boss), 200);
        assertThat(hard.path("data").size()).isEqualTo(2);
        JsonNode rates = call(get("/api/v1/delivery/bounces/rates").header("Authorization", boss), 200)
                .path("data");
        JsonNode shop = null;
        for (JsonNode r : rates) {
            if (r.path("domain").asText().equals("shop.example")) {
                shop = r;
            }
        }
        assertThat(shop).as(rates.toString()).isNotNull();
        assertThat(shop.path("sent").asLong()).isEqualTo(2);
        assertThat(shop.path("hard").asLong()).isEqualTo(2);
        assertThat(shop.path("complaints").asLong()).isEqualTo(1);
        assertThat(shop.path("level").asText()).isEqualTo("FAIL");
        JsonNode summary = call(
                        get("/api/v1/delivery/campaigns/" + campaignId + "/send")
                                .header("Authorization", admin),
                        200)
                .path("data");
        assertThat(summary.path("bounced").asLong()).isEqualTo(2);
        assertThat(summary.path("complained").asLong()).isEqualTo(1);
        call(get("/api/v1/delivery/bounce-mailboxes").header("Authorization", admin), 403);
    }

    /** The HTML part of a sent email, decoded. */
    private static String html(String data) throws Exception {
        jakarta.mail.internet.MimeMessage m = new jakarta.mail.internet.MimeMessage(
                jakarta.mail.Session.getInstance(new java.util.Properties()),
                new java.io.ByteArrayInputStream(data.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return htmlOf(m);
    }

    private static String htmlOf(jakarta.mail.Part p) throws Exception {
        if (p.isMimeType("text/html")) {
            return (String) p.getContent();
        }
        if (p.isMimeType("multipart/*")) {
            jakarta.mail.Multipart mp = (jakarta.mail.Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                String h = htmlOf(mp.getBodyPart(i));
                if (h != null) {
                    return h;
                }
            }
        }
        return null;
    }

    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
            + " (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

    @Test
    void opensAndClicksAreTrackedWithMachinesApart() throws Exception {
        UUID sender = setUp(null);
        UUID sendId = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                sendId,
                campaignId,
                "Spring sale",
                null,
                sender,
                "Shop News",
                "news@shop.example",
                null,
                "Sale",
                null,
                true,
                true));
        sending.emailReady(new SendingEvents.EmailReady(
                sendId,
                campaignId,
                true,
                "<html><body><a href=\"https://shop.example/sale?u={{email}}\">Sale</a>"
                        + "<a href=\"https://shop.example/sale?u={{email}}\">Again</a>"
                        + "<a href=\"mailto:hi@shop.example\">Write</a>"
                        + "<a href=\"https://shop.example/terms\" data-mp-notrack>Terms</a>"
                        + UNSUBSCRIBE + "</body></html>"));
        sending.recipients(new SendingEvents.Recipients(
                sendId, campaignId, 1, true, 1, null, List.of(contact("ana@example.com", "Ana"))));
        assertThat(worker.tick()).isEqualTo(1);
        String body = html(smtp.received.get(0).data());

        Matcher click = Pattern.compile("href=\"https://track\\.example/t/c/([A-Za-z0-9_-]{40})\"")
                .matcher(body);
        assertThat(click.find()).as(body).isTrue();
        String clickToken = click.group(1);
        assertThat(click.find()).isTrue();
        assertThat(click.group(1)).as("the same link twice: one number").isEqualTo(clickToken);
        assertThat(click.find()).isFalse();
        Matcher open = Pattern.compile("<img src=\"https://track\\.example/t/o/([A-Za-z0-9_-]{40})\"")
                .matcher(body);
        assertThat(open.find()).isTrue();
        assertThat(body)
                .contains("mailto:hi@shop.example", "https://shop.example/terms", "https://mail.example/unsubscribe/")
                .doesNotContain("mp-track.invalid");

        // a security scanner checks the link and loads the image first: recorded, not counted
        call(get("/t/c/" + clickToken).header("User-Agent", "Barracuda Sentinel (EE)"), 302);
        assertThat(mvc.perform(get("/t/o/" + open.group(1)).header("User-Agent", "Barracuda Sentinel (EE)"))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        // the person opens it, then clicks twice
        MvcResult image = mvc.perform(get("/t/o/" + open.group(1) + ".gif").header("User-Agent", CHROME))
                .andReturn();
        assertThat(image.getResponse().getStatus()).isEqualTo(200);
        assertThat(image.getResponse().getContentType()).isEqualTo("image/gif");
        assertThat(image.getResponse().getHeader("Cache-Control")).contains("no-store");
        MvcResult go = mvc.perform(get("/t/c/" + clickToken)
                        .header("User-Agent", CHROME)
                        .header("X-Forwarded-For", "81.2.69.160, 10.0.0.1"))
                .andReturn();
        assertThat(go.getResponse().getStatus()).isEqualTo(302);
        assertThat(go.getResponse().getHeader("Location")).isEqualTo("https://shop.example/sale?u=ana%40example.com");
        call(get("/t/c/" + clickToken).header("User-Agent", CHROME), 302);

        // changed or unknown links lead nowhere; a changed image token still gets the image
        char[] changed = clickToken.toCharArray();
        changed[5] = changed[5] == 'A' ? 'B' : 'A';
        MvcResult nowhere = mvc.perform(get("/t/c/" + new String(changed)).header("User-Agent", CHROME))
                .andReturn();
        assertThat(nowhere.getResponse().getStatus()).isEqualTo(404);
        assertThat(nowhere.getResponse().getContentAsString()).contains("This link does not work");
        assertThat(mvc.perform(get("/t/o/" + new String(changed)).header("User-Agent", CHROME))
                        .andReturn()
                        .getResponse()
                        .getContentType())
                .isEqualTo("image/gif");

        Map<String, Object> row = jdbc.queryForMap(
                "select opens, clicks, opened_at, clicked_at from send_message where email = 'ana@example.com'");
        assertThat(row.get("opens")).isEqualTo(1);
        assertThat(row.get("clicks")).isEqualTo(2);
        assertThat(row.get("opened_at")).isNotNull();
        assertThat(row.get("clicked_at")).isNotNull();

        JsonNode e = call(
                        get("/api/v1/delivery/campaigns/" + campaignId + "/engagement")
                                .header("Authorization", admin),
                        200)
                .path("data");
        assertThat(e.path("trackOpens").asBoolean()).isTrue();
        assertThat(e.path("sent").asLong()).isEqualTo(1);
        assertThat(e.path("opened").asLong()).isEqualTo(1);
        assertThat(e.path("opens").asLong()).isEqualTo(1);
        assertThat(e.path("clicked").asLong()).isEqualTo(1);
        assertThat(e.path("clicks").asLong()).isEqualTo(2);
        assertThat(e.path("machineOpens").asLong()).isEqualTo(1);
        assertThat(e.path("machineClicks").asLong()).isEqualTo(1);
        assertThat(e.path("links")).hasSize(1);
        assertThat(e.path("links").get(0).path("url").asText()).isEqualTo("https://shop.example/sale?u={{email}}");
        assertThat(e.path("links").get(0).path("people").asLong()).isEqualTo(1);
        assertThat(e.path("links").get(0).path("clicks").asLong()).isEqualTo(2);
        assertThat(e.path("devices").get(0).path("name").asText()).isEqualTo("Desktop");
        assertThat(e.path("browsers").get(0).path("name").asText()).isEqualTo("Chrome");

        JsonNode log = call(
                        get("/api/v1/delivery/campaigns/" + campaignId + "/messages")
                                .header("Authorization", admin),
                        200)
                .path("data")
                .get(0);
        assertThat(log.path("opens").asInt()).isEqualTo(1);
        assertThat(log.path("clicks").asInt()).isEqualTo(2);

        // the contact's timeline hears of the first open and the first click on the link, once each
        List<String> engaged = jdbc.queryForList(
                "select payload->>'kind' from delivery_outbox_event where event_type = ? order by occurred_at, id",
                String.class,
                "delivery.contact.engaged.v1");
        assertThat(engaged).containsExactly("OPEN", "CLICK");

        // with tracking switched off for the company, new sends track nothing
        String settings = TestJwt.user().perms("deliverability.settings.update").bearer();
        JsonNode rules = call(
                        put("/api/v1/delivery/sending-rules")
                                .header("Authorization", settings)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"trackOpens\":false,\"trackClicks\":false}"),
                        200)
                .path("data");
        assertThat(rules.path("trackOpens").asBoolean()).isFalse();
        assertThat(rules.path("requireVerifiedDomain").asBoolean()).isFalse();
        UUID quiet = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                quiet,
                UUID.randomUUID(),
                "Quiet",
                null,
                sender,
                "Shop News",
                "news@shop.example",
                null,
                "Hi",
                null,
                true,
                true));
        assertThat(jdbc.queryForObject(
                        "select track_opens or track_clicks from send_job where id = ?", Boolean.class, quiet))
                .isFalse();
    }

    @Autowired
    private com.mailpilot.delivery.report.application.CampaignUnsubscribes unsubscribes;

    @Test
    void campaignReportsCountSendsOpensClicksBouncesAndUnsubscribes() throws Exception {
        UUID sender = setUp(null);
        UUID sendId = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();
        sending.requested(new SendingEvents.SendRequested(
                sendId,
                campaignId,
                "Spring, sale",
                null,
                sender,
                "Shop News",
                "news@shop.example",
                null,
                "Sale",
                null,
                true,
                true));
        sending.emailReady(new SendingEvents.EmailReady(
                sendId,
                campaignId,
                true,
                "<html><body><a href=\"https://shop.example/sale\">Sale</a>" + UNSUBSCRIBE + "</body></html>"));
        SendingEvents.Recipient ana = contact("ana@example.com", "Ana");
        sending.recipients(new SendingEvents.Recipients(
                sendId,
                campaignId,
                1,
                true,
                4,
                null,
                List.of(
                        ana,
                        contact("bo@example.com", "Bo"),
                        contact("cy@example.com", "Cy"),
                        contact("reject@example.com", null))));
        assertThat(worker.tick()).isEqualTo(4);
        // ana opens and clicks; bo only opens; reject bounced at once; ana unsubscribes (twice: counted once)
        for (int i = 0; i < smtp.received.size(); i++) {
            String body = html(smtp.received.get(i).data());
            Matcher o = Pattern.compile("/t/o/([A-Za-z0-9_-]{40})").matcher(body);
            Matcher c = Pattern.compile("/t/c/([A-Za-z0-9_-]{40})").matcher(body);
            assertThat(o.find() && c.find()).isTrue();
            String to = smtp.received.get(i).to().toString();
            if (to.contains("ana@") || to.contains("bo@")) {
                mvc.perform(get("/t/o/" + o.group(1)).header("User-Agent", CHROME));
            }
            if (to.contains("ana@")) {
                mvc.perform(get("/t/c/" + c.group(1)).header("User-Agent", CHROME));
            }
        }
        unsubscribes.record(new com.mailpilot.delivery.report.application.CampaignUnsubscribes.Unsubscribed(
                ana.contactId(), campaignId, java.time.Instant.now()));
        unsubscribes.record(new com.mailpilot.delivery.report.application.CampaignUnsubscribes.Unsubscribed(
                ana.contactId(), campaignId, java.time.Instant.now()));

        String reporter = TestJwt.user()
                .perms("analytics.report.view", "analytics.report.export")
                .bearer();
        String today =
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString();
        String period = "?from=" + java.time.LocalDate.parse(today).minusDays(6) + "&to=" + today + "&tz=Asia/Kolkata";
        JsonNode r = call(get("/api/v1/delivery/reports/campaigns" + period).header("Authorization", reporter), 200)
                .path("data");
        assertThat(r.path("days")).hasSize(7);
        JsonNode row = r.path("campaigns").get(0);
        assertThat(row.path("name").asText()).isEqualTo("Spring, sale");
        JsonNode m = row.path("metrics");
        assertThat(m.path("recipients").asLong()).isEqualTo(4);
        assertThat(m.path("sent").asLong()).isEqualTo(4);
        assertThat(m.path("delivered").asLong()).isEqualTo(3);
        assertThat(m.path("bounced").asLong()).isEqualTo(1);
        assertThat(m.path("uniqueOpens").asLong())
                .as("a click counts as an open")
                .isEqualTo(2);
        assertThat(m.path("uniqueClicks").asLong()).isEqualTo(1);
        assertThat(m.path("unsubscribed").asLong()).isEqualTo(1);
        assertThat(m.path("deliveryRate").asDouble()).isEqualTo(0.75);
        assertThat(m.path("bounceRate").asDouble()).isEqualTo(0.25);
        assertThat(m.path("openRate").asDouble()).isCloseTo(2.0 / 3, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(m.path("clickToOpenRate").asDouble()).isEqualTo(0.5);
        assertThat(r.path("totals").path("sent").asLong()).isEqualTo(4);
        assertThat(r.path("options").get(0).path("campaignId").asText()).isEqualTo(campaignId.toString());
        JsonNode day = r.path("days").get(6);
        assertThat(day.path("date").asText()).isEqualTo(today);
        assertThat(day.path("sent").asLong()).isEqualTo(3);
        assertThat(day.path("uniqueOpens").asLong()).isEqualTo(2);
        assertThat(day.path("clicks").asLong()).isEqualTo(1);
        assertThat(day.path("unsubscribes").asLong()).isEqualTo(1);

        // the dashboard (T-04): the same totals and days, campaigns sent and this month's emails
        String figures = TestJwt.user().perms("dashboard.overview.view").bearer();
        JsonNode dash = call(get("/api/v1/delivery/dashboard" + period).header("Authorization", figures), 200)
                .path("data");
        assertThat(dash.path("campaignsSent").asLong()).isEqualTo(1);
        assertThat(dash.path("totals").path("delivered").asLong()).isEqualTo(3);
        assertThat(dash.path("totals").path("bounceRate").asDouble()).isEqualTo(0.25);
        assertThat(dash.path("days")).hasSize(7);
        assertThat(dash.path("sentThisMonth").asLong()).isGreaterThanOrEqualTo(3);
        assertThat(dash.path("monthStart").asText()).endsWith("-01");
        call(get("/api/v1/delivery/dashboard" + period).header("Authorization", reporter), 403);
        // first-time setup (T-05): what the sending side has, and whether tracking can be reached
        JsonNode setup = call(get("/api/v1/delivery/dashboard/setup").header("Authorization", figures), 200)
                .path("data");
        assertThat(setup.path("providers").asLong()).isPositive();
        assertThat(setup.path("campaignsSent").asLong()).isEqualTo(1);
        assertThat(setup.path("tracking").path("baseUrl").asText()).isEqualTo("https://track.example");
        assertThat(setup.path("tracking").path("reachable").asBoolean()).isTrue();
        assertThat(setup.path("unsubscribe").path("baseUrl").asText()).isEqualTo("https://mail.example");
        assertThat(setup.path("unsubscribe").path("reachable").asBoolean()).isTrue();
        call(get("/api/v1/delivery/dashboard/setup").header("Authorization", reporter), 403);

        // another campaign chosen: nothing; a period of the past: nothing
        assertThat(call(
                                get("/api/v1/delivery/reports/campaigns" + period + "&campaignId=" + UUID.randomUUID())
                                        .header("Authorization", reporter),
                                200)
                        .path("data")
                        .path("campaigns"))
                .isEmpty();
        assertThat(call(
                                get("/api/v1/delivery/reports/campaigns?from=2020-01-01&to=2020-01-31")
                                        .header("Authorization", reporter),
                                200)
                        .path("data")
                        .path("totals")
                        .path("openRate")
                        .isNull())
                .isTrue();
        // bad periods
        call(
                get("/api/v1/delivery/reports/campaigns?from=2026-02-01&to=2026-01-01")
                        .header("Authorization", reporter),
                400);
        call(
                get("/api/v1/delivery/reports/campaigns?from=2024-01-01&to=2026-01-01")
                        .header("Authorization", reporter),
                400);
        call(
                get("/api/v1/delivery/reports/campaigns" + period.replace("Asia/Kolkata", "Mars/Base"))
                        .header("Authorization", reporter),
                400);

        MvcResult csv = mvc.perform(get("/api/v1/delivery/reports/campaigns/export" + period)
                        .header("Authorization", reporter))
                .andReturn();
        assertThat(csv.getResponse().getStatus()).isEqualTo(200);
        String text = csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(text)
                .contains("Campaign,Sent on,Recipients,Sent,Delivered,Delivery rate %")
                .contains("\"Spring, sale\"," + today + ",4,4,3,75.00,2,")
                .contains("Total,,4,4,3,75.00");
        String viewer = TestJwt.user().perms("analytics.report.view").bearer();
        assertThat(mvc.perform(get("/api/v1/delivery/reports/campaigns/export" + period)
                                .header("Authorization", viewer))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);
        call(get("/api/v1/delivery/reports/campaigns" + period).header("Authorization", admin), 403);

        // each recipient: who opened, who clicked which link, who bounced or unsubscribed
        String base = "/api/v1/delivery/reports/campaigns/" + campaignId + "/recipients";
        JsonNode overview = call(get(base + "/overview").header("Authorization", reporter), 200)
                .path("data");
        assertThat(overview.path("name").asText()).isEqualTo("Spring, sale");
        assertThat(overview.path("recipients").asLong()).isEqualTo(4);
        assertThat(overview.path("links").get(0).path("url").asText()).isEqualTo("https://shop.example/sale");
        assertThat(overview.path("links").get(0).path("people").asLong()).isEqualTo(1);
        JsonNode all = call(get(base).header("Authorization", reporter), 200);
        assertThat(all.path("data")).hasSize(4);
        assertThat(all.path("meta").path("totalElements").asLong()).isEqualTo(4);
        JsonNode anaRow = all.path("data").get(0);
        assertThat(anaRow.path("email").asText()).isEqualTo("ana@example.com");
        assertThat(anaRow.path("opens").asInt()).isEqualTo(1);
        assertThat(anaRow.path("clicks").asInt()).isEqualTo(1);
        assertThat(anaRow.path("unsubscribedAt").isNull()).isFalse();
        assertThat(anaRow.path("links").get(0).path("url").asText()).isEqualTo("https://shop.example/sale");
        assertThat(anaRow.path("links").get(0).path("clicks").asLong()).isEqualTo(1);
        assertThat(call(get(base + "?show=opened").header("Authorization", reporter), 200)
                        .path("data")
                        .findValuesAsText("email"))
                .containsExactly("ana@example.com", "bo@example.com");
        assertThat(call(get(base + "?show=NOT_OPENED").header("Authorization", reporter), 200)
                        .path("data")
                        .findValuesAsText("email"))
                .containsExactly("cy@example.com");
        assertThat(call(get(base + "?show=BOUNCED").header("Authorization", reporter), 200)
                        .path("data")
                        .findValuesAsText("email"))
                .containsExactly("reject@example.com");
        assertThat(call(get(base + "?show=UNSUBSCRIBED").header("Authorization", reporter), 200)
                        .path("data")
                        .findValuesAsText("email"))
                .containsExactly("ana@example.com");
        assertThat(call(get(base + "?link=https://shop.example/sale&q=AN").header("Authorization", reporter), 200)
                        .path("data")
                        .findValuesAsText("email"))
                .containsExactly("ana@example.com");
        assertThat(call(get(base + "?show=CLICKED&q=bo").header("Authorization", reporter), 200)
                        .path("data"))
                .isEmpty();
        call(get(base + "?show=SOMETIMES").header("Authorization", reporter), 400);
        call(
                get("/api/v1/delivery/reports/campaigns/" + UUID.randomUUID() + "/recipients/overview")
                        .header("Authorization", reporter),
                404);
        call(get(base).header("Authorization", admin), 403);
        MvcResult people = mvc.perform(get(base + "/export?tz=Asia/Kolkata").header("Authorization", reporter))
                .andReturn();
        assertThat(people.getResponse().getStatus()).isEqualTo(200);
        String rows = people.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(rows)
                .contains("Email,Status,Sent,Bounce,First opened,Opens,First clicked,Clicks,Unsubscribed,Link")
                .contains("https://shop.example/sale,1,")
                .contains("reject@example.com,BOUNCED");
        assertThat(mvc.perform(get(base + "/export").header("Authorization", viewer))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);
    }
}
