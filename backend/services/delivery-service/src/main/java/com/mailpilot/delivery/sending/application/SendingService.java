package com.mailpilot.delivery.sending.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.error.MailPilotException;
import com.mailpilot.delivery.provider.application.FromDomains;
import com.mailpilot.delivery.provider.application.MailGateway.DkimKey;
import com.mailpilot.delivery.provider.application.ProviderService;
import com.mailpilot.delivery.provider.application.ProviderService.SendingProvider;
import com.mailpilot.delivery.sender.application.DomainViews.From;
import com.mailpilot.delivery.sender.application.SenderService;
import com.mailpilot.delivery.sender.application.SendingRules;
import com.mailpilot.delivery.sending.application.SendingEvents.EmailReady;
import com.mailpilot.delivery.sending.application.SendingEvents.Progressed;
import com.mailpilot.delivery.sending.application.SendingEvents.Recipient;
import com.mailpilot.delivery.sending.application.SendingEvents.Recipients;
import com.mailpilot.delivery.sending.application.SendingEvents.SendRequested;
import com.mailpilot.delivery.sending.domain.JobStatus;
import com.mailpilot.delivery.sending.domain.MessageStatus;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.sending.domain.SendMessage;
import com.mailpilot.delivery.sending.domain.SendMessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sets up the sends of campaigns (D-04) from three events, which may come in any order after the request:
 * the request makes the send (with its From and provider, checked now), then the email and the recipients
 * fill it; with both in, it is ready for the {@link SendingWorker}. Anything missing fails the send with a
 * reason the campaign shows. Progress goes back to campaign-service.
 */
@Service
public class SendingService {

    private static final Pattern SCRIPT = Pattern.compile("<\\s*script\\b", Pattern.CASE_INSENSITIVE);

    private final SendJobRepository jobs;
    private final SendMessageRepository messages;
    private final ProviderService providers;
    private final SenderService senders;
    private final FromDomains domains;
    private final EventPublisher events;
    private final ObjectMapper json;
    private final Clock clock;
    private final SendingRules rules;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public SendingService(
            SendJobRepository jobs,
            SendMessageRepository messages,
            ProviderService providers,
            SenderService senders,
            FromDomains domains,
            EventPublisher events,
            ObjectMapper json,
            Clock clock,
            SendingRules rules) {
        this.rules = rules;
        this.jobs = jobs;
        this.messages = messages;
        this.providers = providers;
        this.senders = senders;
        this.domains = domains;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    /** A campaign was sent: make its send, with the From and provider as they are now. */
    @Transactional
    public void requested(SendRequested r) {
        if (jobs.existsById(r.sendId())) {
            return;
        }
        Instant now = Instant.now(clock);
        From from = null;
        String problem = null;
        try {
            from = senders.from(r.senderId());
        } catch (MailPilotException e) {
            problem = e.getMessage();
        }
        UUID providerId = null;
        if (problem == null) {
            try {
                providerId =
                        providers.forSending(domains.providerFor(from.email())).id();
            } catch (MailPilotException e) {
                problem = e.getMessage();
            }
        }
        SendJob job = SendJob.of(
                new SendJob.Request(
                        r.sendId(),
                        r.campaignId(),
                        r.ownerId(),
                        r.name(),
                        r.subject(),
                        r.previewText(),
                        from == null ? r.senderId() : from.senderId(),
                        from == null ? r.fromEmail() : from.email(),
                        from == null ? r.fromName() : from.name(),
                        from == null ? r.replyTo() : (r.replyTo() != null ? r.replyTo() : from.replyTo()),
                        rules.trackOpens() && !Boolean.FALSE.equals(r.trackOpens()),
                        rules.trackClicks() && !Boolean.FALSE.equals(r.trackClicks())),
                providerId,
                now);
        jobs.saveAndFlush(job);
        if (problem != null) {
            fail(job, problem);
        }
    }

    /** The campaign's email, as content-service had it when Send was pressed. */
    @Transactional
    public void emailReady(EmailReady e) {
        SendJob job = waiting(e.sendId());
        if (!job.open()) {
            return;
        }
        String html = e.html();
        if (!e.found() || html == null || html.isBlank()) {
            fail(job, "The campaign's email no longer exists or is empty");
        } else if (SCRIPT.matcher(html).find()) {
            fail(job, "The email contains a script, which emails may not have");
        } else if (!Personalizer.hasUnsubscribeLink(html)) {
            fail(job, "The email has no unsubscribe link; add one (the Footer block has it) and send again");
        } else {
            job.useHtml(html);
            job.readyIfComplete();
            jobs.saveAndFlush(job);
        }
    }

    /** A batch of recipients; the last one says how many there are. */
    @Transactional
    public void recipients(Recipients r) {
        SendJob job = waiting(r.sendId());
        if (!job.open()) {
            return;
        }
        if (r.error() != null) {
            fail(job, "Who receives it could not be worked out: " + r.error());
            return;
        }
        List<Recipient> batch = r.recipients() == null ? List.of() : r.recipients();
        if (!batch.isEmpty()) {
            Instant now = Instant.now(clock);
            Set<UUID> present = new HashSet<>(messages.present(
                    job.getId(), batch.stream().map(Recipient::contactId).toList()));
            List<SendMessage> rows = new ArrayList<>();
            for (Recipient c : batch) {
                if (c.contactId() != null && c.email() != null && present.add(c.contactId())) {
                    rows.add(SendMessage.queued(job.getId(), c.contactId(), c.email(), data(c), now));
                }
            }
            messages.saveAll(rows);
            job.received(rows.size());
        }
        if (r.last()) {
            job.allReceived(job.getRecipientsReceived());
            if (job.getRecipientsReceived() == 0) {
                fail(
                        job,
                        "No one receives this campaign: the chosen contacts are unsubscribed, suppressed or left out");
                return;
            }
        }
        job.readyIfComplete();
        jobs.saveAndFlush(job);
    }

    /**
     * Pause, resume or cancel (D-06). An email being sent at that moment still goes; a cancelled send's
     * unfinished emails are marked as not sent.
     */
    @Transactional
    public void control(SendingEvents.Control c) {
        SendJob job = waiting(c.sendId());
        Instant now = Instant.now(clock);
        String by = c.byName() == null ? "someone" : c.byName();
        switch (c.action() == null ? "" : c.action()) {
            case "PAUSE" -> {
                if (job.pause()) {
                    jobs.saveAndFlush(job);
                    publish(job, null);
                    jobs.saveAndFlush(job);
                }
            }
            case "RESUME" -> {
                if (job.resume()) {
                    jobs.saveAndFlush(job);
                    publish(job, null);
                    jobs.saveAndFlush(job);
                }
            }
            case "CANCEL" -> {
                if (job.open()) {
                    for (SendMessage m : messages.unfinished(job.getId())) {
                        m.cancelled("Not sent: the campaign was cancelled by " + by, now);
                        messages.save(m);
                    }
                    messages.flush();
                    job.finish(JobStatus.CANCELLED, "Cancelled by " + by, now);
                    jobs.saveAndFlush(job);
                    publish(job, "Cancelled by " + by);
                    jobs.saveAndFlush(job);
                }
            }
            default -> {
                // an action this version does not know: nothing to do
            }
        }
    }

    // ---- shared with the worker

    /** Ends a send as failed: open messages are given up with the same reason; campaign-service is told. */
    void fail(SendJob job, String reason) {
        Instant now = Instant.now(clock);
        job.finish(JobStatus.FAILED, reason, now);
        jobs.saveAndFlush(job);
        publish(job, reason);
    }

    /** Tells campaign-service how far the send is. */
    void publish(SendJob job, String reason) {
        Map<MessageStatus, Long> counts = counts(job.getId());
        int sent = counts.getOrDefault(MessageStatus.SENT, 0L).intValue();
        int failed = counts.getOrDefault(MessageStatus.FAILED, 0L).intValue()
                + counts.getOrDefault(MessageStatus.BOUNCED, 0L).intValue();
        String status =
                switch (job.getStatus()) {
                    case SENT -> "SENT";
                    case FAILED -> "FAILED";
                    case CANCELLED -> "CANCELLED";
                    case PAUSED -> "PAUSED";
                    default -> "SENDING";
                };
        int total = job.getRecipientsTotal() != null ? job.getRecipientsTotal() : job.getRecipientsReceived();
        events.publish(
                SendingEvents.PROGRESSED,
                "campaign/" + job.getCampaignId(),
                new Progressed(job.getId(), job.getCampaignId(), status, total, sent, failed, reason));
        job.progressed(Instant.now(clock));
    }

    Map<MessageStatus, Long> counts(UUID jobId) {
        Map<MessageStatus, Long> counts = new EnumMap<>(MessageStatus.class);
        for (Object[] row : messages.countByStatus(jobId)) {
            counts.put(MessageStatus.valueOf((String) row[0]), ((Number) row[1]).longValue());
        }
        return counts;
    }

    /** The send, or an error so the event is tried again (the request may come after this event). */
    private SendJob waiting(UUID sendId) {
        return jobs.findById(sendId)
                .orElseThrow(
                        () -> new IllegalStateException("Send " + sendId + " is not made yet; trying again later"));
    }

    private String data(Recipient c) {
        try {
            return json.writeValueAsString(c);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A recipient could not be stored", e);
        }
    }

    /**
     * The provider a send goes through now: the one chosen for the From's domain, else the current default.
     * Changing either (for example away from one that cannot connect) moves sends still going on to it.
     */
    SendingProvider provider(SendJob job) {
        return providers.forSending(domains.providerFor(job.getFromEmail()));
    }

    /** The key MailPilot signs the send's emails with, when its domain's MailPilot DKIM record is in DNS. */
    java.util.Optional<DkimKey> dkim(SendJob job) {
        return domains.dkimFor(job.getFromEmail());
    }
}
