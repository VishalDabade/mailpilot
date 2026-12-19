package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.events.http.EventSignature;
import com.mailpilot.common.events.outbox.OutboxDispatcher;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.identity.account.application.CompanyEmail;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** identity-service keeps the company's email settings that platform-service sends (Company Settings). */
class CompanyEmailIntegrationTest extends IdentityIntegrationTest {

    private static final String PLATFORM_SECRET = "local-dev-platform-events-secret";

    @Autowired
    private CompanyEmail companyEmail;

    @Autowired
    private EnvelopeEncryptor crypto;

    @Autowired
    private OutboxDispatcher dispatcher;

    @BeforeEach
    void noSettings() {
        jdbc.update("delete from company_email_copy");
    }

    private int push(boolean enabled, String fromEmail, long version) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enabled", enabled);
        data.put("fromEmail", fromEmail);
        data.put("fromName", "Acme HR");
        data.put("replyTo", "people@acme.example");
        data.put("host", "smtp.acme.example");
        data.put("port", 465);
        data.put("security", "SSL");
        data.put("username", "hr@acme.example");
        data.put("passwordEnc", crypto.encrypt("s3cret-pass", "company_smtp_password"));
        data.put("version", version);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", UuidV7.generate());
        envelope.put("type", CompanyEmail.CHANGED);
        envelope.put("source", "platform-service");
        envelope.put("subject", "company-email");
        envelope.put("time", Instant.now().toString());
        envelope.put("data", data);
        String body = json.writeValueAsString(envelope);
        long now = Instant.now().getEpochSecond();
        int status = mvc.perform(post("/internal/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(EventSignature.SOURCE_HEADER, "platform-service")
                        .header(EventSignature.TIMESTAMP_HEADER, Long.toString(now))
                        .header(EventSignature.SIGNATURE_HEADER, EventSignature.sign(PLATFORM_SECRET, now, body))
                        .content(body))
                .andReturn()
                .getResponse()
                .getStatus();
        // received events are handled like the outbox, in the background; other tests may have left
        // events waiting ahead of this one, so keep going until nothing is left to claim
        for (int i = 0; i < 20 && dispatcher.dispatchOnce() > 0; i++) {
            // next batch
        }
        return status;
    }

    @Test
    void theCompanySettingsAreKeptAndUsedOnlyWhenSwitchedOn() throws Exception {
        assertThat(companyEmail.active()).isEmpty();

        assertThat(push(true, "hr@acme.example", 2)).isLessThan(300);
        CompanyEmail.Smtp smtp = companyEmail.active().orElseThrow();
        assertThat(smtp.fromEmail()).isEqualTo("hr@acme.example");
        assertThat(smtp.fromName()).isEqualTo("Acme HR");
        assertThat(smtp.replyTo()).isEqualTo("people@acme.example");
        assertThat(smtp.port()).isEqualTo(465);
        assertThat(smtp.security()).isEqualTo("SSL");
        assertThat(smtp.password()).as("decrypted with the shared key").isEqualTo("s3cret-pass");
        assertThat(jdbc.queryForObject("select password_enc from company_email_copy", String.class))
                .as("stored encrypted")
                .doesNotContain("s3cret-pass");

        assertThat(push(true, "old@acme.example", 1)).isLessThan(300);
        assertThat(companyEmail.active().orElseThrow().fromEmail())
                .as("an older version arriving late changes nothing")
                .isEqualTo("hr@acme.example");

        assertThat(push(false, "hr@acme.example", 3)).isLessThan(300);
        assertThat(companyEmail.active())
                .as("switched off: MailPilot's own mail server")
                .isEmpty();
    }

    @Test
    void anUnsignedEventIsRefused() throws Exception {
        String body = "{\"type\":\"" + CompanyEmail.CHANGED + "\"}";
        int status = mvc.perform(post("/internal/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn()
                .getResponse()
                .getStatus();
        assertThat(status).isEqualTo(401);
    }
}
