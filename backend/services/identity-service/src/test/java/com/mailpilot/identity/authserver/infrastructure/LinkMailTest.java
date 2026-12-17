package com.mailpilot.identity.authserver.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.identity.account.application.CompanyEmail;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Account emails go through the company's own mail server when Company Settings switch it on. */
class LinkMailTest {

    private static final URI LINK = URI.create("http://localhost:9081/invite?token=abc");

    @Test
    void withCompanySettingsTheEmailGoesThroughTheCompanyServerFromItsAddress() throws Exception {
        try (FakeSmtpServer system = new FakeSmtpServer("sys", "sys-secret");
                FakeSmtpServer company = new FakeSmtpServer("hr", "hr-secret")) {
            LinkMail mail = new LinkMail(new LinkMail.Settings(
                    "127.0.0.1", system.port(), "NONE", "sys", "sys-secret", "no-reply@mailpilot.local"));
            CompanyEmail.Smtp own = new CompanyEmail.Smtp(
                    "hr@acme.example",
                    "Acme HR",
                    "people@acme.example",
                    "127.0.0.1",
                    company.port(),
                    "NONE",
                    "hr",
                    "hr-secret");

            assertThat(mail.canSend(own)).isTrue();
            mail.send("new@acme.example", "New Person", "Set up your MailPilot account", "Hi", LINK, later(), own);

            FakeSmtpServer.Received got = waitFor(company);
            assertThat(got.from()).contains("hr@acme.example");
            assertThat(got.to()).singleElement().asString().contains("new@acme.example");
            assertThat(got.data()).contains("Acme HR", "Reply-To: people@acme.example", "invite?token=abc");
            assertThat(system.received).as("MailPilot's own server is not used").isEmpty();
        }
    }

    @Test
    void withoutCompanySettingsMailPilotsServerIsUsed() throws Exception {
        try (FakeSmtpServer system = new FakeSmtpServer("sys", "sys-secret")) {
            LinkMail mail = new LinkMail(new LinkMail.Settings(
                    "127.0.0.1", system.port(), "NONE", "sys", "sys-secret", "no-reply@mailpilot.local"));

            mail.send("new@acme.example", "New Person", "Set up your MailPilot account", "Hi", LINK, later(), null);

            assertThat(waitFor(system).from()).contains("no-reply@mailpilot.local");
        }
    }

    @Test
    void withNoServerAtAllNothingCanBeSent() {
        LinkMail mail = new LinkMail(new LinkMail.Settings(null, 0, null, null, null, "no-reply@mailpilot.local"));
        assertThat(mail.canSend(null)).isFalse();
    }

    private static Instant later() {
        return Instant.now().plus(Duration.ofHours(1));
    }

    private static FakeSmtpServer.Received waitFor(FakeSmtpServer server) throws InterruptedException {
        Instant until = Instant.now().plusSeconds(10);
        while (server.received.isEmpty() && Instant.now().isBefore(until)) {
            Thread.sleep(50);
        }
        assertThat(server.received).as("an email arrived").isNotEmpty();
        return server.received.get(0);
    }
}
