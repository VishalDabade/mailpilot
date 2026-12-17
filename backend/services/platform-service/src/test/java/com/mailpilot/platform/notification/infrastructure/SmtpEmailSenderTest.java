package com.mailpilot.platform.notification.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.platform.notification.application.NotificationViews.OutgoingEmail;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SmtpEmailSenderTest {

    private final OutgoingEmail email = new OutgoingEmail(
            UUID.randomUUID(),
            "nina@example.com",
            "Nina <b>",
            "Omar joined MailPilot",
            "Omar (<script>alert(1)</script>) accepted your invitation.",
            "http://localhost:5173/team/users/1?a=1&b=2");

    @Test
    void theHtmlPartEscapesEverythingItShows() {
        String html = SmtpEmailSender.html(email, "Acme & Co", false);
        assertThat(html)
                .doesNotContain("<script>")
                .contains("&lt;script&gt;")
                .contains("Nina &lt;b&gt;")
                .contains("Acme &amp; Co")
                .contains("href=\"http://localhost:5173/team/users/1?a=1&amp;b=2\"");
        assertThat(SmtpEmailSender.html(email, "Acme", true)).contains("cid:logo");
    }

    @Test
    void theTextPartHasTheLinkAndHowToChooseEmails() {
        String text = SmtpEmailSender.text(email, "Acme");
        assertThat(text)
                .contains("Open MailPilot: http://localhost:5173/team/users/1?a=1&b=2")
                .contains("— Acme")
                .contains("My profile");
    }
}
