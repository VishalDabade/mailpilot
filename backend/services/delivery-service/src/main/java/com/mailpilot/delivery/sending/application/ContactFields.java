package com.mailpilot.delivery.sending.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.sending.application.SendingEvents.Recipient;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.sending.domain.SendMessage;
import com.mailpilot.delivery.sending.domain.SendMessageRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Fills an email design in for the contact of an email already sent, with the details that email had. */
@Service
public class ContactFields {

    private final SendMessageRepository messages;
    private final SendJobRepository jobs;
    private final UnsubscribeTokens unsubscribe;
    private final SendingProperties props;
    private final ObjectMapper json;

    public ContactFields(
            SendMessageRepository messages,
            SendJobRepository jobs,
            SendingProperties props,
            @Value("${mailpilot.unsubscribe.secret}") String unsubscribeSecret,
            ObjectMapper json) {
        this.messages = messages;
        this.jobs = jobs;
        this.unsubscribe = new UnsubscribeTokens(unsubscribeSecret);
        this.props = props;
        this.json = json;
    }

    /** The same rules as a campaign: rows by their conditions, variables or their fallbacks, unsubscribe link. */
    public String fill(UUID messageId, String html) {
        SendMessage m = messages.findById(messageId).orElseThrow(() -> NotFoundException.of("Email"));
        SendJob job = jobs.findById(m.getJobId()).orElseThrow(() -> NotFoundException.of("Email"));
        Recipient c;
        try {
            c = json.readValue(m.getData(), Recipient.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the contact's details could not be read", e);
        }
        String link = props.unsubscribeBaseUrl().replaceAll("/+$", "")
                + "/unsubscribe/"
                + unsubscribe.create(m.getContactId(), job.getCampaignId());
        return Personalizer.html(html, c, link, null);
    }

    /** A campaign email as its contact got it: subject and HTML filled in for them. */
    public record SentCopy(String subject, String html) {}

    /**
     * The campaign email this message was, as its contact got it, to show again (in the Sent folder). Its
     * unsubscribe link goes nowhere, so opening the copy can never unsubscribe the contact.
     */
    public SentCopy copy(UUID messageId) {
        SendMessage m = messages.findById(messageId).orElseThrow(() -> NotFoundException.of("Email"));
        SendJob job = jobs.findById(m.getJobId()).orElseThrow(() -> NotFoundException.of("Email"));
        Recipient c = recipient(m.getData());
        String html = job.getHtml() == null ? null : Personalizer.html(job.getHtml(), c, "#", job.getPreviewText());
        return new SentCopy(Personalizer.text(job.getSubject(), c), html);
    }

    /** A subject (or other plain text) filled in with the details a sent email had ({@code send_message.data}). */
    public String text(String text, String data) {
        return Personalizer.text(text, recipient(data));
    }

    private Recipient recipient(String data) {
        try {
            return json.readValue(data, Recipient.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the contact's details could not be read", e);
        }
    }
}
