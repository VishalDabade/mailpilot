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
import com.mailpilot.delivery.precheck.application.LinkProber;
import com.mailpilot.delivery.sender.application.DnsLookup;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Sending domains and senders against real PostgreSQL, with a fake DNS and a fake SMTP server. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_delivery_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.delivery.domain-recheck-enabled=false",
            // the test database is shared with SendingIntegrationTest: no background sending to take its work
            "mailpilot.delivery.sending.enabled=false",
            "mailpilot.delivery.tracking.base-url=https://track.mailpilot.example",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, DomainIntegrationTest.Setup.class})
class DomainIntegrationTest {

    private static final String DOMAINS = "/api/v1/delivery/domains";
    private static final String SENDERS = "/api/v1/delivery/senders";

    /** name → TXT records; a name in FAILING makes the lookup fail. */
    static final Map<String, List<String>> DNS = new ConcurrentHashMap<>();

    static final Map<String, List<String>> CNAMES = new ConcurrentHashMap<>();

    static final Set<String> FAILING = ConcurrentHashMap.newKeySet();

    /** The web addresses the checks before sending opened (a fake: paths with "gone" are broken). */
    static final List<String> OPENED = new java.util.concurrent.CopyOnWriteArrayList<>();

    @TestConfiguration
    static class Setup {
        @Bean
        FlywayMigrationStrategy cleanThenMigrate() {
            return (Flyway flyway) -> {
                flyway.clean();
                flyway.migrate();
            };
        }

        @Bean
        @Primary
        LinkProber fakeLinks() {
            return (uri, image) -> {
                OPENED.add(uri.toString());
                return uri.getPath().contains("gone")
                        ? new LinkProber.Probe(LinkProber.Outcome.BROKEN, 404, "text/html", -1)
                        : new LinkProber.Probe(LinkProber.Outcome.OK, 200, image ? "image/png" : "text/html", 2048);
            };
        }

        @Bean
        @Primary
        DnsLookup fakeDns() {
            return new DnsLookup() {
                @Override
                public List<String> txt(String name) {
                    if (FAILING.contains(name)) {
                        throw new DnsLookup.DnsFailure("timed out", null);
                    }
                    return DNS.getOrDefault(name, List.of());
                }

                @Override
                public List<String> cname(String name) {
                    return CNAMES.getOrDefault(name, List.of());
                }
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
            .email("ada@example.com")
            .perms(
                    "deliverability.domain.view",
                    "deliverability.domain.create",
                    "deliverability.domain.delete",
                    "deliverability.sender.view",
                    "deliverability.sender.create",
                    "deliverability.sender.update",
                    "deliverability.sender.delete",
                    "deliverability.provider.delete",
                    "deliverability.provider.view",
                    "deliverability.provider.create",
                    "deliverability.provider.update",
                    "design.template.test",
                    "deliverability.settings.update")
            .bearer();

    private void requireVerifiedDomain(boolean on) throws Exception {
        JsonNode r = call(as(admin, put("/api/v1/delivery/sending-rules"), Map.of("requireVerifiedDomain", on)), 200)
                .path("data");
        assertThat(r.path("requireVerifiedDomain").asBoolean()).isEqualTo(on);
    }

    @BeforeEach
    void clean() throws Exception {
        DNS.clear();
        CNAMES.clear();
        FAILING.clear();
        OPENED.clear();
        smtp = new FakeSmtpServer("mailer", "pw");
        jdbc.update("delete from test_email");
        jdbc.update("delete from sender");
        jdbc.update("delete from delivery_setting");
        jdbc.update("delete from sending_domain");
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

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder r, Object body)
            throws Exception {
        return r.header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    private static JsonNode record(JsonNode domain, String key) {
        for (JsonNode r : domain.path("records")) {
            if (r.path("key").asText().equals(key)) {
                return r;
            }
        }
        throw new AssertionError("no " + key + " record in " + domain);
    }

    private int notifications(String kind) {
        return jdbc.queryForObject(
                "select count(*) from delivery_outbox_event where subject = ?", Integer.class, "notification/" + kind);
    }

    @Test
    void domainsAreVerifiedByTheirDnsRecordsAndSendersUseThem() throws Exception {
        requireVerifiedDomain(true);
        // a pasted link is reduced to its domain
        JsonNode added = call(as(admin, post(DOMAINS), Map.of("name", "https://News.Example.COM/welcome")), 201)
                .path("data");
        String id = added.path("id").asText();
        String name = "news.example.com";
        assertThat(added.path("name").asText()).isEqualTo(name);
        assertThat(added.path("status").asText()).isEqualTo("PENDING");
        JsonNode ownership = record(added, "OWNERSHIP");
        assertThat(ownership.path("host").asText()).isEqualTo("_mailpilot." + name);
        assertThat(ownership.path("value").asText()).startsWith("mailpilot-verification=");
        assertThat(ownership.path("ok").isNull()).as("not checked yet").isTrue();
        JsonNode dkim = record(added, "DKIM");
        assertThat(dkim.path("host").asText()).isEqualTo("mailpilot._domainkey." + name);
        assertThat(dkim.path("value").asText()).startsWith("v=DKIM1; k=rsa; p=MII");
        assertThat(record(added, "SPF").path("value").asText()).isEqualTo("v=spf1 mx ~all");
        String stored = jdbc.queryForObject(
                "select dkim_private_key_enc from sending_domain where id = cast(? as uuid)", String.class, id);
        assertThat(stored).startsWith("v1.");
        assertThat(added.toString()).doesNotContain(stored);

        // what cannot be added
        assertThat(code(call(as(admin, post(DOMAINS), Map.of("name", "gmail.com")), 422)))
                .isEqualTo("MAIL_SERVICE_DOMAIN");
        assertThat(code(call(as(admin, post(DOMAINS), Map.of("name", "not a domain")), 422)))
                .isEqualTo("INVALID_DOMAIN");
        assertThat(code(call(as(admin, post(DOMAINS), Map.of("name", "localhost")), 422)))
                .isEqualTo("INVALID_DOMAIN");
        assertThat(code(call(as(admin, post(DOMAINS), Map.of("name", "NEWS.example.com.")), 422)))
                .isEqualTo("DOMAIN_TAKEN");

        // no sender before the domain is verified
        Map<String, Object> sender = new HashMap<>(Map.of("email", "News@news.example.com", "name", "Acme News"));
        assertThat(code(call(as(admin, post(SENDERS), sender), 422))).isEqualTo("DOMAIN_NOT_VERIFIED");
        assertThat(code(call(as(admin, post(SENDERS), Map.of("email", "a@other.example", "name", "A")), 422)))
                .isEqualTo("DOMAIN_NOT_ADDED");

        // only the ownership record: still pending
        DNS.put("_mailpilot." + name, List.of(ownership.path("value").asText()));
        JsonNode first = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(first.path("status").asText()).isEqualTo("PENDING");
        assertThat(record(first, "OWNERSHIP").path("ok").asBoolean()).isTrue();
        assertThat(record(first, "DKIM").path("ok").asBoolean()).isFalse();
        assertThat(first.path("checkProblem").asText()).isEqualTo("MailPilot could not find the DKIM record");
        assertThat(first.path("version").asLong())
                .as("checks leave the version alone")
                .isEqualTo(added.path("version").asLong());

        // with the DKIM key (spaces and quotes as some DNS hosts show it), Amazon SES as the default provider
        // and SPF and DMARC records that need changes
        String key = dkim.path("value").asText().substring("v=DKIM1; k=rsa; p=".length());
        DNS.put(
                "mailpilot._domainkey." + name,
                List.of("v=DKIM1; k=rsa; p=" + key.substring(0, 200) + " " + key.substring(200)));
        DNS.put(name, List.of("google-site-verification=abc", "v=spf1 include:_spf.google.com ~all"));
        DNS.put("_dmarc." + name, List.of("v=DMARC1; p=none; rua=mailto:d@example.com"));
        call(
                as(
                        admin,
                        post("/api/v1/delivery/providers"),
                        Map.of(
                                "name", "SES",
                                "kind", "AMAZON_SES",
                                "region", "eu-west-1",
                                "username", "AKIA",
                                "password", "pw")),
                201);
        JsonNode verified = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(verified.path("status").asText()).isEqualTo("VERIFIED");
        assertThat(verified.path("verifiedAt").isNull()).isFalse();
        assertThat(verified.path("checkProblem").isNull()).isTrue();
        JsonNode spf = record(verified, "SPF");
        assertThat(spf.path("ok").asBoolean()).as("it does not name Amazon SES").isFalse();
        assertThat(spf.path("found").asText()).isEqualTo("v=spf1 include:_spf.google.com ~all");
        assertThat(spf.path("value").asText()).isEqualTo("v=spf1 include:_spf.google.com include:amazonses.com ~all");
        JsonNode dmarc = record(verified, "DMARC");
        assertThat(dmarc.path("ok").asBoolean()).isTrue();
        assertThat(dmarc.path("advice").asText()).contains("p=none");
        assertThat(notifications("deliverability.domain_verified")).isEqualTo(1);

        // two SPF records: one is allowed, the advice merges them
        DNS.put(name, List.of("v=spf1 include:_spf.google.com ~all", "v=spf1 include:amazonses.com -all"));
        JsonNode two = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(record(two, "SPF").path("ok").asBoolean()).isFalse();
        assertThat(record(two, "SPF").path("advice").asText()).contains("more than one SPF record");
        assertThat(record(two, "SPF").path("value").asText())
                .isEqualTo("v=spf1 include:_spf.google.com include:amazonses.com -all");
        DNS.put(name, List.of("v=spf1 include:_spf.google.com include:amazonses.com ~all"));
        assertThat(record(
                                call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                                        .path("data"),
                                "SPF")
                        .path("ok")
                        .asBoolean())
                .isTrue();
        assertThat(notifications("deliverability.domain_verified"))
                .as("told once")
                .isEqualTo(1);

        // senders on the verified domain
        JsonNode news = call(as(admin, post(SENDERS), sender), 201).path("data");
        assertThat(news.path("email").asText()).isEqualTo("News@news.example.com");
        assertThat(news.path("isDefault").asBoolean()).isTrue();
        assertThat(news.path("canSend").asBoolean()).isTrue();
        assertThat(code(call(as(admin, post(SENDERS), Map.of("email", "news@NEWS.example.com", "name", "x")), 422)))
                .isEqualTo("SENDER_TAKEN");
        JsonNode help = call(
                        as(
                                admin,
                                post(SENDERS),
                                Map.of(
                                        "email",
                                        "help@news.example.com",
                                        "name",
                                        "Acme Help",
                                        "replyTo",
                                        "support@acme.example")),
                        201)
                .path("data");
        assertThat(help.path("isDefault").asBoolean()).isFalse();
        assertThat(code(call(delete(SENDERS + "/" + news.path("id").asText()).header("Authorization", admin), 422)))
                .isEqualTo("DEFAULT_SENDER");
        JsonNode renamed = call(
                        as(
                                admin,
                                put(SENDERS + "/" + help.path("id").asText()),
                                Map.of("version", help.path("version").asLong(), "name", "Acme Support")),
                        200)
                .path("data");
        assertThat(renamed.path("name").asText()).isEqualTo("Acme Support");
        assertThat(renamed.path("replyTo").isNull()).isTrue();
        call(as(admin, post(SENDERS + "/" + help.path("id").asText() + "/default"), Map.of()), 200);
        JsonNode senders =
                call(get(SENDERS).header("Authorization", admin), 200).path("data");
        assertThat(senders.findValues("isDefault").stream()
                        .filter(JsonNode::asBoolean)
                        .count())
                .isEqualTo(1);

        // a test email from a sender, through an SMTP provider
        String smtpId = call(
                        as(
                                admin,
                                post("/api/v1/delivery/providers"),
                                Map.of(
                                        "name", "Office",
                                        "kind", "SMTP",
                                        "host", "127.0.0.1",
                                        "port", smtp.port(),
                                        "security", "NONE",
                                        "username", "mailer",
                                        "password", "pw")),
                        201)
                .path("data")
                .path("id")
                .asText();
        Map<String, Object> email = new HashMap<>();
        email.put("providerId", smtpId);
        email.put("senderId", news.path("id").asText());
        email.put("to", List.of("me@acme.example"));
        email.put("subject", "Hello");
        email.put("html", "<p>Hi</p>");
        call(as(admin, post("/api/v1/delivery/test-emails"), email), 200);
        assertThat(smtp.received.get(0).data()).contains("From: Acme News <News@news.example.com>");
        // without a sender or an address: the default sender
        email.remove("senderId");
        call(as(admin, post("/api/v1/delivery/test-emails"), email), 200);
        assertThat(smtp.received.get(1).data())
                .contains("From: Acme Support <help@news.example.com>")
                .doesNotContain("Reply-To");

        // the DNS cannot be asked: the result stays, the reason is shown
        FAILING.add("_mailpilot." + name);
        JsonNode failed = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(failed.path("status").asText()).isEqualTo("VERIFIED");
        assertThat(failed.path("checkProblem").asText()).isEqualTo("DNS could not be asked: timed out");
        FAILING.clear();

        // the ownership record is removed: it needs attention, and its senders cannot send
        DNS.remove("_mailpilot." + name);
        JsonNode broken = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(broken.path("status").asText()).isEqualTo("NEEDS_ATTENTION");
        assertThat(broken.path("checkProblem").asText()).isEqualTo("MailPilot could not find the ownership record");
        assertThat(notifications("deliverability.domain_failing")).isEqualTo(1);
        assertThat(call(get(SENDERS).header("Authorization", admin), 200)
                        .path("data")
                        .path(0)
                        .path("canSend")
                        .asBoolean())
                .isFalse();
        email.put("senderId", news.path("id").asText());
        assertThat(code(call(as(admin, post("/api/v1/delivery/test-emails"), email), 422)))
                .isEqualTo("SENDER_CANNOT_SEND");

        // a domain with senders stays until they are deleted
        assertThat(code(call(delete(DOMAINS + "/" + id).header("Authorization", admin), 422)))
                .isEqualTo("DOMAIN_IN_USE");
        call(delete(SENDERS + "/" + news.path("id").asText()).header("Authorization", admin), 204);
        call(delete(SENDERS + "/" + help.path("id").asText()).header("Authorization", admin), 204);
        call(delete(DOMAINS + "/" + id).header("Authorization", admin), 204);
        call(get(DOMAINS + "/" + id).header("Authorization", admin), 404);
    }

    @Test
    void domainVerificationIsOptionalByDefault() throws Exception {
        JsonNode rules = call(get("/api/v1/delivery/sending-rules").header("Authorization", admin), 200)
                .path("data");
        assertThat(rules.path("requireVerifiedDomain").asBoolean()).isFalse();

        // any address can be a sender, and it can send
        JsonNode s = call(as(admin, post(SENDERS), Map.of("email", "info@shop.example", "name", "Shop")), 201)
                .path("data");
        assertThat(s.path("domainStatus").asText()).isEqualTo("NOT_ADDED");
        assertThat(s.path("domainName").asText()).isEqualTo("shop.example");
        assertThat(s.path("canSend").asBoolean()).isTrue();
        String smtpId = call(
                        as(
                                admin,
                                post("/api/v1/delivery/providers"),
                                Map.of(
                                        "name", "Office",
                                        "kind", "SMTP",
                                        "host", "127.0.0.1",
                                        "port", smtp.port(),
                                        "security", "NONE",
                                        "username", "mailer",
                                        "password", "pw")),
                        201)
                .path("data")
                .path("id")
                .asText();
        Map<String, Object> email = new HashMap<>();
        email.put("providerId", smtpId);
        email.put("to", List.of("me@acme.example"));
        email.put("subject", "Hi");
        email.put("html", "<p>Hi</p>");
        call(as(admin, post("/api/v1/delivery/test-emails"), email), 200);
        assertThat(smtp.received.get(0).data()).contains("From: Shop <info@shop.example>");

        // adding its domain later links the sender to it; deleting the domain keeps the sender
        String domainId = call(as(admin, post(DOMAINS), Map.of("name", "shop.example")), 201)
                .path("data")
                .path("id")
                .asText();
        JsonNode linked = call(get(SENDERS).header("Authorization", admin), 200)
                .path("data")
                .path(0);
        assertThat(linked.path("domainId").asText()).isEqualTo(domainId);
        assertThat(linked.path("domainStatus").asText()).isEqualTo("PENDING");
        assertThat(linked.path("canSend").asBoolean()).isTrue();

        // made required: senders on domains that are not verified stop
        requireVerifiedDomain(true);
        assertThat(call(get("/api/v1/delivery/sending-rules").header("Authorization", admin), 200)
                        .path("data")
                        .path("sendersAffected")
                        .asLong())
                .isEqualTo(1);
        assertThat(call(get(SENDERS).header("Authorization", admin), 200)
                        .path("data")
                        .path(0)
                        .path("canSend")
                        .asBoolean())
                .isFalse();
        assertThat(code(call(as(admin, post("/api/v1/delivery/test-emails"), email), 422)))
                .isEqualTo("SENDER_CANNOT_SEND");
        assertThat(code(call(as(admin, post(SENDERS), Map.of("email", "x@other.example", "name", "X")), 422)))
                .isEqualTo("DOMAIN_NOT_ADDED");
        assertThat(code(call(delete(DOMAINS + "/" + domainId).header("Authorization", admin), 422)))
                .isEqualTo("DOMAIN_IN_USE");

        // optional again: the domain can go, the sender stays and sends
        requireVerifiedDomain(false);
        call(delete(DOMAINS + "/" + domainId).header("Authorization", admin), 204);
        JsonNode kept = call(get(SENDERS).header("Authorization", admin), 200)
                .path("data")
                .path(0);
        assertThat(kept.path("domainId").isNull()).isTrue();
        assertThat(kept.path("canSend").asBoolean()).isTrue();

        // only people allowed to change sending rules may change them
        String viewer = TestJwt.user().perms("deliverability.sender.view").bearer();
        call(get("/api/v1/delivery/sending-rules").header("Authorization", viewer), 200);
        call(as(viewer, put("/api/v1/delivery/sending-rules"), Map.of("requireVerifiedDomain", true)), 403);
    }

    @Test
    void eachDomainSendsThroughItsOwnProviderSignedWithItsOwnKey() throws Exception {
        String name = "signed.example.com";
        JsonNode added =
                call(as(admin, post(DOMAINS), Map.of("name", name)), 201).path("data");
        String id = added.path("id").asText();
        String dkimRecord = record(added, "DKIM").path("value").asText();
        DNS.put(
                "_mailpilot." + name,
                List.of(record(added, "OWNERSHIP").path("value").asText()));
        DNS.put("mailpilot._domainkey." + name, List.of(dkimRecord));
        assertThat(call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("VERIFIED");

        Map<String, Object> smtpProvider = new HashMap<>(Map.of(
                "name", "Default",
                "kind", "SMTP",
                "host", "127.0.0.1",
                "port", smtp.port(),
                "security", "NONE",
                "username", "mailer",
                "password", "pw"));
        call(as(admin, post("/api/v1/delivery/providers"), smtpProvider), 201);
        try (FakeSmtpServer own = new FakeSmtpServer("own", "pw2")) {
            smtpProvider.putAll(Map.of("name", "Own", "port", own.port(), "username", "own", "password", "pw2"));
            String ownId = call(as(admin, post("/api/v1/delivery/providers"), smtpProvider), 201)
                    .path("data")
                    .path("id")
                    .asText();

            JsonNode routed = call(as(admin, put(DOMAINS + "/" + id + "/provider"), Map.of("providerId", ownId)), 200)
                    .path("data");
            assertThat(routed.path("providerId").asText()).isEqualTo(ownId);
            assertThat(routed.path("health").path("providerChosen").asBoolean()).isTrue();
            assertThat(routed.path("health").path("providerName").asText()).isEqualTo("Own");
            assertThat(routed.path("health").path("items").toString())
                    .as("MailPilot's record is in DNS, so MailPilot signs")
                    .contains("MailPilot signs every email from " + name);

            // a sender on the domain: its test email goes through the domain's provider, signed
            String sender = call(as(admin, post(SENDERS), Map.of("email", "news@" + name, "name", "News")), 201)
                    .path("data")
                    .path("id")
                    .asText();
            Map<String, Object> email = new HashMap<>();
            email.put("senderId", sender);
            email.put("to", List.of("me@acme.example"));
            email.put("subject", "Signed");
            email.put("html", "<p>Hi ✓ there</p>");
            call(as(admin, post("/api/v1/delivery/test-emails"), email), 200);
            assertThat(smtp.received).as("not the default provider").isEmpty();
            String message = DkimVerifier.fromSmtpData(own.received.get(0).data());
            assertThat(DkimVerifier.signatureTags(message))
                    .containsEntry("d", name)
                    .containsEntry("s", "mailpilot");
            assertThat(DkimVerifier.verify(message, DkimVerifier.keyOf(dkimRecord)))
                    .as("verifies with the key in DNS")
                    .isTrue();

            // an address on no added domain: the default provider, not signed
            email.remove("senderId");
            email.put("fromEmail", "someone@plain.example");
            call(as(admin, post("/api/v1/delivery/test-emails"), email), 200);
            assertThat(smtp.received.get(0).data()).doesNotContain("DKIM-Signature");

            // without MailPilot's record in DNS: not signed (a failing signature would hurt)
            DNS.remove("mailpilot._domainkey." + name);
            call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200);
            email.remove("fromEmail");
            email.put("senderId", sender);
            call(as(admin, post("/api/v1/delivery/test-emails"), email), 200);
            assertThat(own.received.get(1).data()).doesNotContain("DKIM-Signature");

            // a provider sending for domains stays until they use another one
            assertThat(code(call(delete("/api/v1/delivery/providers/" + ownId).header("Authorization", admin), 422)))
                    .isEqualTo("PROVIDER_IN_USE");
            Map<String, Object> toDefault = new HashMap<>();
            toDefault.put("providerId", null);
            JsonNode back = call(as(admin, put(DOMAINS + "/" + id + "/provider"), toDefault), 200)
                    .path("data");
            assertThat(back.path("providerId").isNull()).isTrue();
            assertThat(back.path("health").path("providerName").asText()).isEqualTo("Default");
            call(delete("/api/v1/delivery/providers/" + ownId).header("Authorization", admin), 204);
        }
    }

    @Test
    void inboxReadinessFollowsTheProviderUsedNow() throws Exception {
        String name = "ready.example.com";
        String id = call(as(admin, post(DOMAINS), Map.of("name", name)), 201)
                .path("data")
                .path("id")
                .asText();
        call(
                as(
                        admin,
                        post("/api/v1/delivery/providers"),
                        Map.of(
                                "name", "Office",
                                "kind", "SMTP",
                                "host", "smtp.office365.com",
                                "port", 587,
                                "security", "STARTTLS",
                                "username", "news@" + name,
                                "password", "pw")),
                201);
        JsonNode before = call(get(DOMAINS + "/" + id).header("Authorization", admin), 200)
                .path("data")
                .path("health");
        assertThat(before.path("verdict").asText()).isEqualTo("NOT_CHECKED");
        assertThat(before.path("providerName").asText()).isEqualTo("Microsoft 365");

        // SPF names Hostinger only, no DKIM of Microsoft 365, DMARC quarantine: spam
        DNS.put(name, List.of("v=spf1 include:_spf.mail.hostinger.com ~all"));
        DNS.put("_dmarc." + name, List.of("v=DMARC1; p=quarantine"));
        JsonNode spam = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(spam.path("health").path("verdict").asText()).isEqualTo("SPAM");
        assertThat(record(spam, "SPF").path("ok").asBoolean())
                .as("judged against Microsoft 365, the provider used now")
                .isFalse();
        JsonNode spfFix = spam.path("health").path("items").get(0);
        assertThat(spfFix.path("key").asText()).isEqualTo("SPF");
        assertThat(spfFix.path("record").path("value").asText())
                .isEqualTo("v=spf1 include:_spf.mail.hostinger.com include:spf.protection.outlook.com ~all");

        // Microsoft 365 signs (selector1) and SPF names it: good
        DNS.put(name, List.of("v=spf1 include:_spf.mail.hostinger.com include:spf.protection.outlook.com ~all"));
        DNS.put("selector1._domainkey." + name, List.of("v=DKIM1; k=rsa; p=MIIBexample"));
        JsonNode good = call(as(admin, post(DOMAINS + "/" + id + "/check"), Map.of()), 200)
                .path("data");
        assertThat(good.path("health").path("verdict").asText()).isEqualTo("GOOD");
        assertThat(jdbc.queryForObject(
                        "select provider_dkim_found from sending_domain where id = cast(? as uuid)", String.class, id))
                .isEqualTo("selector1");

        // a selector name typed for the provider
        assertThat(code(call(
                        as(admin, put(DOMAINS + "/" + id + "/dkim-selector"), Map.of("selector", "bad name!")), 422)))
                .isEqualTo("INVALID_SELECTOR");
        assertThat(code(call(
                        as(admin, put(DOMAINS + "/" + id + "/dkim-selector"), Map.of("selector", "mailpilot")), 422)))
                .isEqualTo("MAILPILOT_SELECTOR");
        DNS.put("custom7._domainkey." + name, List.of("v=DKIM1; p=MIIBother"));
        JsonNode typed = call(
                        as(admin, put(DOMAINS + "/" + id + "/dkim-selector"), Map.of("selector", "Custom7._domainkey")),
                        200)
                .path("data");
        assertThat(typed.path("dkimSelector").asText()).isEqualTo("custom7");
        assertThat(jdbc.queryForObject(
                        "select provider_dkim_found from sending_domain where id = cast(? as uuid)", String.class, id))
                .isEqualTo("selector1,custom7");

        // the list carries the verdict too
        JsonNode list = call(get(DOMAINS).header("Authorization", admin), 200).path("data");
        assertThat(list.get(0).path("health").path("verdict").asText()).isEqualTo("GOOD");
    }

    @Test
    void checksBeforeSendingFindWhatToFix() throws Exception {
        String name = "news.example.com";
        JsonNode added =
                call(as(admin, post(DOMAINS), Map.of("name", name)), 201).path("data");
        DNS.put(
                "_mailpilot." + name,
                List.of(record(added, "OWNERSHIP").path("value").asText()));
        DNS.put(
                "mailpilot._domainkey." + name,
                List.of(record(added, "DKIM").path("value").asText()));
        call(as(admin, post(DOMAINS + "/" + added.path("id").asText() + "/check"), Map.of()), 200);
        String sender = call(as(admin, post(SENDERS), Map.of("email", "hello@" + name, "name", "News")), 201)
                .path("data")
                .path("id")
                .asText();
        String campaigner = TestJwt.user().perms("campaign.campaign.update").bearer();
        String words = "<p>" + "Here is what changed this spring in the product and the team. ".repeat(8) + "</p>";
        String footer = "<p><a href=\"{{unsubscribe_url}}\">Unsubscribe</a></p>";
        String html = words
                + "<a href=\"https://shop.example.org/spring\">Spring offers</a>"
                + "<a href=\"https://shop.example.org/gone\">Old offer</a>"
                + "<img src=\"https://cdn.example.org/logo.png\" alt=\"Logo\">"
                + footer;
        Map<String, Object> in = new HashMap<>(
                Map.of("html", html, "subject", "Spring news", "previewText", "What is new", "senderId", sender));

        // no provider yet: nothing can be sent; the broken link is found
        JsonNode r = call(as(campaigner, post("/api/v1/delivery/pre-send-checks"), in), 200)
                .path("data");
        assertThat(r.path("verdict").asText()).isEqualTo("BLOCKED");
        assertThat(r.path("linksChecked").asInt()).isEqualTo(3);
        assertThat(r.path("items").toString())
                .contains("The link \u201cOld offer\u201d is broken (404)")
                .contains("There is no email provider to send through")
                .contains("The image loads");
        assertThat(OPENED).hasSize(3);

        // what sites answered is kept: checking again opens nothing
        call(as(campaigner, post("/api/v1/delivery/pre-send-checks"), in), 200);
        assertThat(OPENED).hasSize(3);

        // with a provider and the link fixed, it may be sent; the domain's missing SPF and DMARC are advice
        call(
                as(
                        admin,
                        post("/api/v1/delivery/providers"),
                        Map.of(
                                "name", "Default",
                                "kind", "SMTP",
                                "host", "127.0.0.1",
                                "port", smtp.port(),
                                "security", "NONE",
                                "username", "mailer",
                                "password", "pw")),
                201);
        in.put("html", html.replace("<a href=\"https://shop.example.org/gone\">Old offer</a>", ""));
        r = call(as(campaigner, post("/api/v1/delivery/pre-send-checks"), in), 200)
                .path("data");
        assertThat(r.path("failures").asInt()).as(r.toString()).isZero();
        assertThat(r.path("verdict").asText()).isEqualTo("WARNINGS");
        JsonNode senderItem = null;
        for (JsonNode i : r.path("items")) {
            if (i.path("group").asText().equals("SENDER")) {
                senderItem = i;
            }
        }
        assertThat(senderItem).isNotNull();
        assertThat(senderItem.path("level").asText()).isEqualTo("WARN");
        assertThat(senderItem.path("title").asText()).contains("spam");

        // an unknown sender cannot send
        in.put("senderId", "00000000-0000-7000-8000-000000000001");
        assertThat(call(as(campaigner, post("/api/v1/delivery/pre-send-checks"), in), 200)
                        .path("data")
                        .path("items")
                        .toString())
                .contains("The sender cannot send");

        // only people who may change campaigns run the checks
        call(
                as(
                        TestJwt.user().perms("deliverability.domain.view").bearer(),
                        post("/api/v1/delivery/pre-send-checks"),
                        in),
                403);
    }

    @Autowired
    private com.mailpilot.delivery.tracking.application.TrackingService tracking;

    @Test
    void aDomainCanUseItsOwnTrackingHostOnceItsCnameIsFound() throws Exception {
        String id = call(as(admin, post(DOMAINS), Map.of("name", "shop.example")), 201)
                .path("data")
                .path("id")
                .asText();
        assertThat(tracking.baseFor("news@shop.example")).isEqualTo("https://track.mailpilot.example");

        JsonNode wrong =
                call(as(admin, put(DOMAINS + "/" + id + "/tracking-host"), Map.of("host", "track.other.example")), 422);
        assertThat(code(wrong)).isEqualTo("TRACKING_HOST_NOT_ON_DOMAIN");
        call(as(admin, put(DOMAINS + "/" + id + "/tracking-host"), Map.of("host", "not a host")), 422);

        // set, but its CNAME is not in DNS yet: links keep MailPilot's own address
        JsonNode d = call(
                        as(
                                admin,
                                put(DOMAINS + "/" + id + "/tracking-host"),
                                Map.of("host", "https://Track.Shop.example/")),
                        200)
                .path("data")
                .path("tracking");
        assertThat(d.path("host").asText()).isEqualTo("track.shop.example");
        assertThat(d.path("ok").asBoolean()).isFalse();
        assertThat(d.path("target").asText()).isEqualTo("track.mailpilot.example");
        assertThat(tracking.baseFor("news@shop.example")).isEqualTo("https://track.mailpilot.example");

        CNAMES.put("track.shop.example", List.of("track.mailpilot.example."));
        d = call(post(DOMAINS + "/" + id + "/check").header("Authorization", admin), 200)
                .path("data")
                .path("tracking");
        assertThat(d.path("ok").asBoolean()).isTrue();
        assertThat(tracking.baseFor("News@Shop.Example")).isEqualTo("https://track.shop.example");
        assertThat(tracking.baseFor("news@other.example")).isEqualTo("https://track.mailpilot.example");

        // cleared: back to MailPilot's own address
        d = call(as(admin, put(DOMAINS + "/" + id + "/tracking-host"), Map.of("host", "")), 200)
                .path("data")
                .path("tracking");
        assertThat(d.path("host").isNull()).isTrue();
        assertThat(tracking.baseFor("news@shop.example")).isEqualTo("https://track.mailpilot.example");
    }

    @Test
    void permissions() throws Exception {
        String viewer = TestJwt.user()
                .perms("deliverability.domain.view", "deliverability.sender.view")
                .bearer();
        call(get(DOMAINS).header("Authorization", viewer), 200);
        call(get(SENDERS).header("Authorization", viewer), 200);
        call(as(viewer, post(DOMAINS), Map.of("name", "acme.example")), 403);
        call(as(viewer, post(SENDERS), Map.of("email", "a@acme.example", "name", "A")), 403);
        // people who send test emails may list senders, to choose one
        String tester = TestJwt.user().perms("design.template.test").bearer();
        call(get(SENDERS).header("Authorization", tester), 200);
        call(get(DOMAINS).header("Authorization", tester), 403);
        call(get(DOMAINS), 401);
    }
}
