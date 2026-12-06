package com.mailpilot.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.notification.config.MailGateways.RecordingMailGateway;
import com.mailpilot.notification.email.application.PlatformEmailSender;
import com.mailpilot.notification.email.domain.OutgoingEmail;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Platform emails on real MySQL: verification email from the event, delivery, retry, dedupe. */
@MailPilotIntegrationTest
class PlatformEmailIntegrationTest {

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    PlatformEmailSender sender;

    @Autowired
    RecordingMailGateway mail;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    void cleanMailbox() {
        mail.down(false);
        mail.clear();
        jdbc.sql("UPDATE platform_email SET status = 'FAILED' WHERE status = 'PENDING'")
                .update();
    }

    private EventEnvelope verificationRequested(String email, String url) {
        UUID tenant = UuidV7.next();
        return new EventEnvelope(
                UuidV7.next(),
                "EmailVerificationRequested",
                1,
                Instant.now(),
                "UserAccount",
                UUID.randomUUID(),
                tenant,
                null,
                null,
                "trace-1",
                json.valueToTree(Map.of(
                        "email",
                        email,
                        "name",
                        "Asha <script>",
                        "verifyUrl",
                        url,
                        "expiresAt",
                        "2026-12-06T10:00:00Z")));
    }

    @Test
    void verificationEventBecomesOneEscapedEmailWithTheLink() {
        String url = "http://localhost:9083/verify-email?token=abc123";
        EventEnvelope event = verificationRequested("asha@acme.test", url);

        assertThat(dispatcher.dispatch(event)).isEqualTo(1);
        assertThat(dispatcher.dispatch(event))
                .as("redelivery does not queue a second email")
                .isZero();
        assertThat(sender.sendDue()).isEqualTo(1);

        assertThat(mail.sent()).hasSize(1);
        OutgoingEmail sent = mail.sent().get(0);
        assertThat(sent.to()).isEqualTo("asha@acme.test");
        assertThat(sent.subject()).isEqualTo("Verify your email for MailPilot");
        assertThat(sent.text()).contains(url).contains("Hi Asha <script>,");
        assertThat(sent.html())
                .contains("href=\"" + url + "\"")
                .contains("Asha &lt;script&gt;")
                .doesNotContain("<script>");
        assertThat(sender.sendDue()).as("sent once").isZero();
    }

    @Test
    void failedDeliveryIsRetriedLaterWithTheErrorRecorded() {
        dispatcher.dispatch(verificationRequested("ravi@acme.test", "https://app.example/verify-email?token=x"));
        mail.down(true);
        assertThat(sender.sendDue()).isZero();

        var row = jdbc.sql(
                        "SELECT status, attempts, last_error, next_attempt_at FROM platform_email WHERE recipient = ? ORDER BY created_at DESC LIMIT 1")
                .param("ravi@acme.test")
                .query((rs, i) -> Map.of(
                        "status", rs.getString(1),
                        "attempts", rs.getInt(2),
                        "error", rs.getString(3),
                        "next", rs.getTimestamp(4).toInstant()))
                .single();
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("error")).contains("mail transport unavailable");
        assertThat((Instant) row.get("next")).isAfter(Instant.now().plusSeconds(20));

        mail.down(false);
        assertThat(sender.sendDue()).as("not due yet").isZero();
        jdbc.sql("UPDATE platform_email SET next_attempt_at = UTC_TIMESTAMP(6) WHERE recipient = ?")
                .param("ravi@acme.test")
                .update();
        assertThat(sender.sendDue()).isEqualTo(1);
    }

    @Test
    void eventsWithoutAnHttpLinkAreRejected() {
        EventEnvelope bad = verificationRequested("x@acme.test", "javascript:alert(1)");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> dispatcher.dispatch(bad))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM processed_event WHERE event_id = ?")
                        .param(UuidBytes.toBytes(bad.eventId()))
                        .query(Long.class)
                        .single())
                .as("not marked processed, so a fixed producer can resend")
                .isZero();
    }

    private EventEnvelope event(String type, Map<String, Object> payload) {
        return new EventEnvelope(
                UuidV7.next(),
                type,
                1,
                Instant.now(),
                "UserAccount",
                UUID.randomUUID(),
                UuidV7.next(),
                null,
                null,
                "trace-2",
                json.valueToTree(payload));
    }

    @Test
    void invitationEventEmailsTheAcceptLinkFromTheInviter() {
        String url = "http://localhost:9083/invite?token=inv123";
        assertThat(dispatcher.dispatch(event(
                        "UserInvited",
                        Map.of(
                                "email", "ivan@acme.test",
                                "name", "Ivan",
                                "inviterName", "Olivia Owner",
                                "acceptUrl", url,
                                "expiresAt", "2026-12-12T10:00:00Z"))))
                .isEqualTo(1);
        assertThat(sender.sendDue()).isEqualTo(1);
        OutgoingEmail sent = mail.sent().get(0);
        assertThat(sent.to()).isEqualTo("ivan@acme.test");
        assertThat(sent.subject()).isEqualTo("Olivia Owner invited you to MailPilot");
        assertThat(sent.text()).contains(url).contains("Olivia Owner invited you");
        assertThat(sent.html()).contains("href=\"" + url + "\"").contains("Accept invitation");
    }

    @Test
    void passwordResetEventEmailsTheResetLink() {
        String url = "https://app.example/reset-password?token=r1";
        assertThat(dispatcher.dispatch(event(
                        "PasswordResetRequested", Map.of("email", "asha@acme.test", "name", "Asha", "resetUrl", url))))
                .isEqualTo(1);
        assertThat(sender.sendDue()).isEqualTo(1);
        OutgoingEmail sent = mail.sent().get(0);
        assertThat(sent.subject()).isEqualTo("Reset your MailPilot password");
        assertThat(sent.text()).contains(url).contains("60 minutes");
        assertThat(sent.html()).contains("href=\"" + url + "\"");

        EventEnvelope bad = event("PasswordResetRequested", Map.of("email", "asha@acme.test", "resetUrl", "ftp://x"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> dispatcher.dispatch(bad))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mfaResetByAnAdminSendsASecurityNotice() {
        assertThat(dispatcher.dispatch(
                        event("MfaDisabled", Map.of("email", "maya@acme.test", "name", "Maya", "by", "ADMIN"))))
                .isEqualTo(1);
        assertThat(sender.sendDue()).isEqualTo(1);
        OutgoingEmail sent = mail.sent().get(0);
        assertThat(sent.subject()).isEqualTo("Your two-step sign-in was reset");
        assertThat(sent.text())
                .contains("An administrator of your company reset")
                .doesNotContain("[#");
        assertThat(sent.html()).contains("an administrator of your company reset");

        mail.clear();
        dispatcher.dispatch(event("MfaDisabled", Map.of("email", "maya@acme.test", "name", "Maya", "by", "SELF")));
        sender.sendDue();
        assertThat(mail.sent().get(0).subject()).isEqualTo("Two-step sign-in was turned off");
        assertThat(mail.sent().get(0).text())
                .contains("turned off")
                .doesNotContain("administrator of your company reset");
    }

    @Test
    void newDeviceSignInSendsSecurityNotice() {
        assertThat(dispatcher.dispatch(event(
                        "NewDeviceSignIn",
                        Map.of(
                                "email", "maya@acme.test",
                                "name", "Maya",
                                "device", "Firefox on Linux",
                                "ip", "203.0.113.7",
                                "signedInAt", "2026-12-06T10:15:00Z",
                                "sessionsUrl", "http://localhost:5174/account"))))
                .isEqualTo(1);
        assertThat(sender.sendDue()).isEqualTo(1);
        OutgoingEmail sent = mail.sent().get(0);
        assertThat(sent.subject()).isEqualTo("New sign-in to your MailPilot account");
        assertThat(sent.text())
                .contains("Firefox on Linux", "203.0.113.7", "6 Dec 2026, 10:15 UTC", "http://localhost:5174/account")
                .doesNotContain("[(");
        assertThat(sent.html()).contains("href=\"http://localhost:5174/account\"");
    }
}
