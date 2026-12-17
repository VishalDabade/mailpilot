package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.http.EventSignature;
import com.mailpilot.common.events.notify.NotificationRequest;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.outbox.OutboxDispatcher;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.platform.notification.application.NotificationService;
import com.mailpilot.platform.notification.domain.NotificationEmail;
import com.mailpilot.platform.notification.domain.NotificationEmailRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** The notification centre (F-06): requests in, notifications and emails out, by each person's choices. */
class NotificationIntegrationTest extends PlatformIntegrationTest {

    private static final String ME = "/api/v1/platform/me";

    @Autowired
    private NotificationService notifications;

    @Autowired
    private OutboxDispatcher dispatcher;

    @Autowired
    private RecordingEmailSender mail;

    @Autowired
    private NotificationEmailRepository emailQueue;

    private TestJwt.Builder person;

    @BeforeEach
    void aPerson() throws Exception {
        person = TestJwt.user().name("Nina Notified");
        mail.sent.clear();
        mail.failing = false;
        // Own formats, so the texts do not depend on what other tests did to the company defaults
        call(
                withJson(
                                put(ME + "/preferences"),
                                Map.of(
                                        "version", 0,
                                        "timeZone", "Asia/Kolkata",
                                        "language", "en-IN",
                                        "dateFormat", "YYYY_MM_DD",
                                        "timeFormat", "H24"))
                        .header("Authorization", token()),
                200);
    }

    private String token() {
        return person.bearer();
    }

    private Recipient recipient() {
        return new Recipient(person.userId(), "nina@example.com", "Nina Notified");
    }

    private UUID deliver(String kind, Map<String, String> params, String link) {
        UUID request = UuidV7.generate();
        notifications.deliver(request, new NotificationRequest(kind, List.of(recipient()), params, link));
        return request;
    }

    private JsonNode page(String query) throws Exception {
        return call(get(ME + "/notifications" + query).header("Authorization", token()), 200)
                .path("data");
    }

    private List<NotificationEmail> emails() {
        return emailQueue.findAllByUserIdOrderByCreatedAt(person.userId());
    }

    @Test
    void aSignedRequestFromIdentityBecomesANotificationAndAnEmailOnce() throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("kind", "security.account_locked");
        data.put(
                "recipients",
                List.of(Map.of("userId", person.userId(), "email", "nina@example.com", "name", "Nina Notified")));
        data.put("params", Map.of("until", "2026-12-14T08:00:00Z"));
        data.put("link", null);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", UuidV7.generate());
        envelope.put("type", NotificationRequest.EVENT_TYPE);
        envelope.put("source", "identity-service");
        envelope.put("subject", "notification/security.account_locked");
        envelope.put("time", Instant.now().toString());
        envelope.put("data", data);
        String body = json.writeValueAsString(envelope);
        for (int i = 0; i < 2; i++) {
            long now = Instant.now().getEpochSecond();
            call(
                    post("/internal/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header(EventSignature.SOURCE_HEADER, "identity-service")
                            .header(EventSignature.TIMESTAMP_HEADER, Long.toString(now))
                            .header(
                                    EventSignature.SIGNATURE_HEADER,
                                    EventSignature.sign("local-dev-identity-events-secret", now, body))
                            .content(body),
                    202);
        }
        dispatcher.dispatchOnce();
        dispatcher.dispatchOnce();

        JsonNode page = page("");
        assertThat(page.path("unreadCount").asLong()).isEqualTo(1);
        JsonNode n = page.path("items").get(0);
        assertThat(n.path("title").asText()).isEqualTo("Your account was locked");
        assertThat(n.path("body").asText()).contains("2026-12-14, 13:30 (Asia/Kolkata)");
        assertThat(n.path("category").asText()).isEqualTo("SECURITY");

        assertThat(emails()).hasSize(1);
        assertThat(emails().getFirst().getToAddress()).isEqualTo("nina@example.com");
        assertThat(call(get(ME + "/notifications/unread-count").header("Authorization", token()), 200)
                        .path("data")
                        .path("count")
                        .asLong())
                .isEqualTo(1);
    }

    @Test
    void choicesDecideTheChannelsButSecurityNoticesStayOn() throws Exception {
        JsonNode defaults = call(get(ME + "/notification-preferences").header("Authorization", token()), 200)
                .path("data");
        assertThat(defaults.toString())
                .contains("security.password_changed", "team.invitation_accepted", "team.invitation_expired");

        JsonNode chosen = call(
                        withJson(
                                        put(ME + "/notification-preferences"),
                                        Map.of(
                                                "preferences",
                                                List.of(Map.of(
                                                        "kind", "team.invitation_accepted",
                                                        "inApp", false,
                                                        "email", true))))
                                .header("Authorization", token()),
                        200)
                .path("data");
        JsonNode accepted = null;
        for (JsonNode p : chosen) {
            if (p.path("kind").asText().equals("team.invitation_accepted")) {
                accepted = p;
            }
        }
        assertThat(accepted.path("inApp").asBoolean()).isFalse();
        assertThat(accepted.path("email").asBoolean()).isTrue();

        deliver("team.invitation_accepted", Map.of("name", "Omar", "email", "omar@example.com"), "/team/users/x");
        assertThat(page("").path("items")).isEmpty();
        assertThat(emails()).hasSize(1);
        assertThat(emails().getFirst().getSubject()).isEqualTo("Omar joined MailPilot");
        assertThat(emails().getFirst().getLink()).isEqualTo("http://localhost:5173/team/users/x");

        JsonNode refused = call(
                withJson(
                                put(ME + "/notification-preferences"),
                                Map.of(
                                        "preferences",
                                        List.of(Map.of(
                                                "kind", "security.access_changed", "inApp", true, "email", false))))
                        .header("Authorization", token()),
                400);
        assertThat(refused.path("error").path("details").toString()).contains("NOTIFICATION_LOCKED");
        call(
                withJson(
                                put(ME + "/notification-preferences"),
                                Map.of(
                                        "preferences",
                                        List.of(Map.of("kind", "no.such_kind", "inApp", true, "email", true))))
                        .header("Authorization", token()),
                400);
    }

    @Test
    void peopleReadOnlyTheirOwnNotificationsPageByPage() throws Exception {
        for (int i = 0; i < 3; i++) {
            deliver("team.invitation_expired", Map.of("name", "Guest " + i, "email", "g@x", "expiredAt", "soon"), null);
        }
        JsonNode first = page("?size=2");
        assertThat(first.path("items")).hasSize(2);
        assertThat(first.path("items").get(0).path("title").asText()).isEqualTo("Invitation to Guest 2 expired");
        JsonNode second = page("?size=2&before=" + first.path("nextBefore").asText());
        assertThat(second.path("items")).hasSize(1);
        assertThat(second.path("nextBefore").isNull()).isTrue();

        String id = first.path("items").get(0).path("id").asText();
        String stranger = TestJwt.user().bearer();
        call(post(ME + "/notifications/" + id + "/read").header("Authorization", stranger), 404);
        assertThat(page("?unreadOnly=true").path("unreadCount").asLong()).isEqualTo(3);

        JsonNode read = call(post(ME + "/notifications/" + id + "/read").header("Authorization", token()), 200);
        assertThat(read.path("data").path("readAt").isNull()).isFalse();
        assertThat(page("?unreadOnly=true").path("items")).hasSize(2);

        call(post(ME + "/notifications/read-all").header("Authorization", token()), 200);
        assertThat(page("").path("unreadCount").asLong()).isZero();
        call(get(ME + "/notifications"), 401);
    }

    @Test
    void emailsGoOutAndAFailureWaitsAndTriesAgain() {
        deliver("security.access_changed", Map.of("by", "Asha Admin", "what", "roles"), "/profile");
        mail.failing = true;
        notifications.sendDue(mail);
        NotificationEmail waiting = emails().getFirst();
        assertThat(waiting.getStatus()).isEqualTo(NotificationEmail.PENDING);
        assertThat(waiting.getAttempts()).isEqualTo(1);
        assertThat(waiting.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(waiting.getLastError()).contains("SMTP server not reachable");

        mail.failing = false;
        jdbc.update(
                "update notification_email set next_attempt_at = now() - interval '1 minute' where id = ?",
                waiting.getId());
        notifications.sendDue(mail);
        assertThat(emails().getFirst().getStatus()).isEqualTo(NotificationEmail.SENT);
        assertThat(mail.sent).hasSize(1);
        assertThat(mail.sent.getFirst().subject()).isEqualTo("Your access changed");
        assertThat(mail.sent.getFirst().body()).startsWith("Asha Admin changed your roles.");

        // Given up after the last attempt
        deliver("security.access_changed", Map.of("by", "Asha Admin", "what", "exceptions"), null);
        mail.failing = true;
        for (int i = 0; i < NotificationEmail.MAX_ATTEMPTS; i++) {
            jdbc.update(
                    "update notification_email set next_attempt_at = now() - interval '1 minute' where status = 'PENDING'");
            notifications.sendDue(mail);
        }
        assertThat(emails()).extracting(NotificationEmail::getStatus).contains(NotificationEmail.FAILED);
    }

    @Test
    void unknownKindsAreDroppedAndLinksStayInsideTheApp() throws Exception {
        deliver("campaign.not_yet_built", Map.of(), "/campaigns");
        assertThat(page("").path("items")).isEmpty();

        deliver("team.invitation_expired", Map.of("name", "Eve"), "https://evil.example/phish");
        JsonNode n = page("").path("items").get(0);
        assertThat(n.path("link").isNull()).isTrue();
        assertThat(n.path("body").asText()).contains("{email}"); // a missing value stays visible, never blank
    }
}
