package com.mailpilot.delivery.bounce.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.bounce.application.ReportParser.Report;
import com.mailpilot.delivery.bounce.application.ReportParser.Type;
import com.mailpilot.delivery.bounce.domain.BounceKind;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public class ReportParserTest {

    public static final UUID OURS = UUID.fromString("01a28936-ef91-745e-80be-e4ad37875d65");

    /** A delivery status notification as Gmail and Microsoft send them (RFC 3464). */
    public static String dsn(String action, String status, String diagnostic) {
        return String.join(
                "\r\n",
                "From: Mail Delivery Subsystem <mailer-daemon@googlemail.com>",
                "To: news@shop.example",
                "Subject: Delivery Status Notification (Failure)",
                "Message-ID: <report-1@mx.google.com>",
                "MIME-Version: 1.0",
                "Content-Type: multipart/report; report-type=delivery-status; boundary=\"b1\"",
                "",
                "--b1",
                "Content-Type: text/plain; charset=UTF-8",
                "",
                "Your message wasn't delivered to ann@example.org.",
                "",
                "--b1",
                "Content-Type: message/delivery-status",
                "",
                "Reporting-MTA: dns; mx.google.com",
                "Arrival-Date: Fri, 18 Dec 2026 10:00:00 +0000",
                "",
                "Final-Recipient: rfc822; Ann@Example.org",
                "Action: " + action,
                "Status: " + status,
                "Diagnostic-Code: smtp; " + diagnostic,
                "  (continued on the next line)",
                "",
                "--b1",
                "Content-Type: text/rfc822-headers",
                "",
                "From: Shop <news@shop.example>",
                "To: ann@example.org",
                "Subject: Winter sale",
                "Message-ID: <" + OURS + "@shop.example>",
                "X-MailPilot-Message: " + OURS,
                "",
                "--b1--",
                "");
    }

    private static Optional<Report> parse(String raw) {
        return ReportParser.parse(raw.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsAHardBounce() {
        Report r = parse(dsn("failed", "5.1.1", "550 5.1.1 The email account that you tried to reach does not exist."))
                .orElseThrow();
        assertThat(r.type()).isEqualTo(Type.BOUNCE);
        assertThat(r.reportId()).isEqualTo("<report-1@mx.google.com>");
        assertThat(r.messageId()).isEqualTo(OURS);
        assertThat(r.recipients()).hasSize(1);
        ReportParser.Recipient ann = r.recipients().get(0);
        assertThat(ann.email()).isEqualTo("ann@example.org");
        assertThat(ann.status()).isEqualTo("5.1.1");
        assertThat(ann.kind()).isEqualTo(BounceKind.HARD);
        assertThat(ann.diagnostic()).startsWith("550 5.1.1 The email account").endsWith("(continued on the next line)");
    }

    @Test
    void readsSoftAndBlocked() {
        assertThat(parse(dsn("failed", "5.2.2", "552 5.2.2 Mailbox full"))
                        .orElseThrow()
                        .recipients()
                        .get(0)
                        .kind())
                .isEqualTo(BounceKind.SOFT);
        assertThat(parse(dsn("failed", "5.7.1", "550 5.7.1 Message rejected as spam"))
                        .orElseThrow()
                        .recipients()
                        .get(0)
                        .kind())
                .isEqualTo(BounceKind.BLOCKED);
    }

    @Test
    void delayWarningsAndReceiptsAreNotBounces() {
        assertThat(parse(dsn("delayed", "4.4.7", "Still trying"))).isEmpty();
        assertThat(parse(dsn("delivered", "2.0.0", "250 OK"))).isEmpty();
    }

    @Test
    void readsASpamComplaint() {
        String arf = String.join(
                "\r\n",
                "From: feedbackloop@comcast.example",
                "To: abuse@shop.example",
                "Subject: Abuse report",
                "Message-ID: <arf-7@fbl.example>",
                "MIME-Version: 1.0",
                "Content-Type: multipart/report; report-type=feedback-report; boundary=\"b2\"",
                "",
                "--b2",
                "Content-Type: text/plain",
                "",
                "This is an email abuse report.",
                "",
                "--b2",
                "Content-Type: message/feedback-report",
                "",
                "Feedback-Type: abuse",
                "User-Agent: SomeGenerator/1.0",
                "Version: 1",
                "Original-Rcpt-To: <bob@example.net>",
                "",
                "--b2",
                "Content-Type: message/rfc822",
                "",
                "From: news@shop.example",
                "To: bob@example.net",
                "Subject: Winter sale",
                "X-MailPilot-Message: " + OURS,
                "",
                "Hello",
                "--b2--",
                "");
        Report r = parse(arf).orElseThrow();
        assertThat(r.type()).isEqualTo(Type.COMPLAINT);
        assertThat(r.messageId()).isEqualTo(OURS);
        assertThat(r.recipients().get(0).email()).isEqualTo("bob@example.net");
        assertThat(r.recipients().get(0).kind()).isEqualTo(BounceKind.COMPLAINT);
    }

    @Test
    void readsAnUndeliverableEmailThatQuotesOurs() {
        String loose = String.join(
                "\r\n",
                "From: MAILER-DAEMON@mail.example",
                "To: news@shop.example",
                "Subject: Undelivered Mail Returned to Sender",
                "Content-Type: text/plain",
                "",
                "I'm sorry to have to inform you that your message could not be delivered.",
                "<cat@example.com>: host mx.example.com said: 550 Requested action not taken: mailbox unavailable",
                "",
                "------ This is a copy of the message's headers. ------",
                "X-MailPilot-Message: " + OURS,
                "");
        Report r = parse(loose).orElseThrow();
        assertThat(r.messageId()).isEqualTo(OURS);
        assertThat(r.recipients().get(0).kind()).isEqualTo(BounceKind.HARD);
        assertThat(r.recipients().get(0).email()).isEqualTo("cat@example.com");
    }

    @Test
    void ordinaryEmailsAreNotReports() {
        String reply = String.join(
                "\r\n",
                "From: Dan <dan@example.com>",
                "To: news@shop.example",
                "Subject: Re: Winter sale",
                "Content-Type: text/plain",
                "",
                "Thanks, see you there!",
                "");
        assertThat(parse(reply)).isEmpty();
        // an "Undeliverable" email about something MailPilot did not send is left alone
        assertThat(parse(reply.replace("Re: Winter sale", "Undeliverable: hello")))
                .isEmpty();
        assertThat(ReportParser.parse(new byte[0])).isEmpty();
        assertThat(ReportParser.parse(null)).isEmpty();
    }
}
