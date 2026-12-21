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
}
