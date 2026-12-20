package com.mailpilot.delivery.sending.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.web.error.MailPilotException;
import com.mailpilot.delivery.bounce.application.BounceService;
import com.mailpilot.delivery.provider.application.MailGateway;
import com.mailpilot.delivery.provider.application.MailGateway.DkimKey;
import com.mailpilot.delivery.provider.application.MailGateway.MailFailure;
import com.mailpilot.delivery.provider.application.MailGateway.Outcome;
import com.mailpilot.delivery.provider.application.MailGateway.Outgoing;
import com.mailpilot.delivery.provider.application.MailGateway.Result;
import com.mailpilot.delivery.provider.application.MailText;
import com.mailpilot.delivery.provider.application.ProviderService.SendingProvider;
import com.mailpilot.delivery.sending.application.SendingEvents.Recipient;
import com.mailpilot.delivery.sending.domain.JobStatus;
import com.mailpilot.delivery.sending.domain.MessageStatus;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.sending.domain.SendMessage;
import com.mailpilot.delivery.sending.domain.SendMessageRepository;
import com.mailpilot.delivery.tracking.application.TrackingService;
import com.mailpilot.delivery.tracking.application.TrackingService.ForSend;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends ready campaigns (D-04), one batch per call: the next send by priority, as many of its due emails
 * as the provider's limits allow now (per second, hour and day; at most {@link SendingProperties#batch()}),
 * over one SMTP connection. Each email is personalized for its contact, with its own unsubscribe link and
 * the one-click List-Unsubscribe headers. Temporary refusals are tried again after the retry delays, then
 * given up; permanent ones are not tried again. Works across several instances (rows are reserved with
 * {@code FOR UPDATE SKIP LOCKED}).
 */
@Service
public class SendingWorker {

    private static final Logger LOG = LoggerFactory.getLogger(SendingWorker.class);

    private final SendJobRepository jobs;
    private final SendMessageRepository messages;
    private final SendingService sending;
    private final MailGateway mail;
    private final SendingProperties props;
    private final UnsubscribeTokens unsubscribe;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final BounceService bounces;
    private final TrackingService tracking;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public SendingWorker(
            SendJobRepository jobs,
            SendMessageRepository messages,
            SendingService sending,
            MailGateway mail,
            SendingProperties props,
            @Value("${mailpilot.unsubscribe.secret}") String unsubscribeSecret,
            ObjectMapper json,
            PlatformTransactionManager transactions,
            Clock clock,
            BounceService bounces,
            TrackingService tracking) {
        this.jobs = jobs;
        this.messages = messages;
        this.sending = sending;
        this.mail = mail;
        this.props = props;
        this.unsubscribe = new UnsubscribeTokens(unsubscribeSecret);
        this.json = json;
        this.tx = new TransactionTemplate(transactions);
        this.clock = clock;
        this.bounces = bounces;
        this.tracking = tracking;
    }

    /** One batch of one send. Returns how many emails it tried (0: nothing to do now). */
    public int tick() {
        Instant now = Instant.now(clock);
        UUID jobId = tx.execute(s -> {
            List<UUID> due = jobs.nextDue(now);
            if (due.isEmpty()) {
                return null;
            }
            jobs.lock(due.get(0), now.plus(props.lease()));
            return due.get(0);
        });
        if (jobId == null) {
            return 0;
        }
        SendJob job = jobs.findById(jobId).orElseThrow();
        SendingProvider provider;
        try {
            provider = sending.provider(job);
        } catch (MailPilotException e) {
            tx.executeWithoutResult(s -> failOpen(job, "The email provider cannot be used: " + e.getMessage()));
            return 0;
        }
        if (!provider.id().equals(job.getProviderId())) {
            tx.executeWithoutResult(s -> jobs.useProvider(jobId, provider.id()));
        }
        int budget = budget(provider, now);
        if (budget <= 0) {
            // the provider's limit is reached: look again in a while
            tx.executeWithoutResult(s -> jobs.lock(jobId, now.plusSeconds(provider.perHour() == null ? 1 : 30)));
            return 0;
        }
        List<SendMessage> batch = tx.execute(s -> {
            List<UUID> ids = messages.due(jobId, now, budget);
            if (ids.isEmpty()) {
                return List.of();
            }
            messages.claim(ids, now.plus(props.lease()), now);
            if (job.getStatus() == JobStatus.READY) {
                SendJob fresh = jobs.findById(jobId).orElseThrow();
                fresh.start(now);
                jobs.saveAndFlush(fresh);
                sending.publish(fresh, null);
                jobs.saveAndFlush(fresh);
            }
            return messages.findAllById(ids);
        });
        if (batch == null || batch.isEmpty()) {
            tx.executeWithoutResult(s -> finishIfDone(jobId, now));
            return 0;
        }
        send(job, provider, batch);
        return batch.size();
    }

    private void send(SendJob job, SendingProvider provider, List<SendMessage> batch) {
        // signed by MailPilot with the From domain's own key, when its record is in DNS
        DkimKey dkim = sending.dkim(job).orElse(null);
        // open image and click links (T-02), when the send tracks them
        ForSend tracked;
        try {
            tracked = tracking.forSend(job).orElse(null);
        } catch (RuntimeException e) {
            LOG.warn("Tracking could not be prepared for send {}: sent without it", job.getId(), e);
            tracked = null;
        }
        List<Outgoing> emails = new ArrayList<>();
        List<SendMessage> sendable = new ArrayList<>();
        List<String> messageIds = new ArrayList<>();
        Map<SendMessage, String> broken = new LinkedHashMap<>();
        for (SendMessage m : batch) {
            try {
                String messageId = "<" + m.getId() + "@" + domainOf(job.getFromEmail()) + ">";
                emails.add(email(job, m, messageId, tracked).signedWith(dkim));
                sendable.add(m);
                messageIds.add(messageId);
            } catch (RuntimeException e) {
                broken.put(m, "The email could not be made for this contact: " + e.getMessage());
            }
        }
        List<Result> results;
        try {
            results = emails.isEmpty() ? List.of() : mail.sendEach(provider.settings(), emails);
        } catch (MailFailure f) {
            if (f.signIn()) {
                tx.executeWithoutResult(s -> failOpen(job, f.getMessage()));
                return;
            }
            results = sendable.stream()
                    .map(x -> new Result(Outcome.TEMPORARY, f.getMessage()))
                    .toList();
        }
        List<Result> outcome = results;
        tx.executeWithoutResult(s -> {
            Instant now = Instant.now(clock);
            List<SendMessage> changed = new ArrayList<>();
            for (int i = 0; i < sendable.size(); i++) {
                SendMessage m = messages.findById(sendable.get(i).getId()).orElseThrow();
                Result r = outcome.get(i);
                switch (r.outcome()) {
                    case SENT -> m.sent(provider.id(), messageIds.get(i), r.reply(), now);
                    case BOUNCED -> {
                        m.refused(provider.id(), MessageStatus.BOUNCED, r.reply(), now);
                        bounces.refusedWhileSending(m, job, provider.id(), r.reply(), true);
                    }
                    case PERMANENT -> {
                        m.refused(provider.id(), MessageStatus.FAILED, r.reply(), now);
                        bounces.refusedWhileSending(m, job, provider.id(), r.reply(), false);
                    }
                    default -> m.deferred(provider.id(), r.reply(), retryAt(m.getAttempts(), now), now);
                }
                changed.add(m);
            }
            for (Map.Entry<SendMessage, String> b : broken.entrySet()) {
                SendMessage m = messages.findById(b.getKey().getId()).orElseThrow();
                m.refused(provider.id(), MessageStatus.FAILED, b.getValue(), now);
                changed.add(m);
            }
            messages.saveAll(changed);
            messages.flush();
            if (!finishIfDone(job.getId(), now)) {
                SendJob fresh = jobs.findById(job.getId()).orElseThrow();
                if (fresh.getLastProgressAt() == null
                        || fresh.getLastProgressAt().plus(props.progressEvery()).isBefore(now)) {
                    sending.publish(fresh, null);
                    jobs.saveAndFlush(fresh);
                }
            }
        });
    }

    /** The email for one contact. */
    private Outgoing email(SendJob job, SendMessage m, String messageId, ForSend tracked) throws RuntimeException {
        Recipient c;
        try {
            c = json.readValue(m.getData(), Recipient.class);
        } catch (Exception e) {
            throw new IllegalStateException("the contact's details could not be read", e);
        }
        String link = props.unsubscribeBaseUrl().replaceAll("/+$", "")
                + "/unsubscribe/"
                + unsubscribe.create(m.getContactId(), job.getCampaignId());
        String html = tracked == null
                ? Personalizer.html(job.getHtml(), c, link, job.getPreviewText())
                : tracked.finish(Personalizer.html(tracked.html(), c, link, job.getPreviewText()), m.getId());
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Message-ID", messageId);
        headers.put("List-Unsubscribe", "<" + link + ">");
        headers.put("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        headers.put("X-MailPilot-Campaign", job.getCampaignId().toString());
        headers.put("X-MailPilot-Message", m.getId().toString());
        return new Outgoing(
                job.getFromEmail(),
                job.getFromName(),
                job.getReplyTo(),
                List.of(m.getEmail()),
                Personalizer.text(job.getSubject(), c),
                html,
                MailText.of(html),
                headers);
    }

    /** How many emails may go now within the provider's limits. */
    private int budget(SendingProvider p, Instant now) {
        int n = Math.max(1, props.batch());
        if (p.perSecond() != null) {
            n = Math.min(n, p.perSecond() - (int) messages.sentSince(p.id(), now.minusSeconds(1)));
        }
        if (p.perHour() != null) {
            n = Math.min(n, p.perHour() - (int) messages.sentSince(p.id(), now.minus(Duration.ofHours(1))));
        }
        if (p.perDay() != null) {
            n = Math.min(n, p.perDay() - (int) messages.sentSince(p.id(), now.minus(Duration.ofDays(1))));
        }
        return n;
    }

    /** The time to try again after this many tries, or null to give up. */
    private Instant retryAt(int attemptsBefore, Instant now) {
        List<Duration> delays = props.retryDelays();
        return attemptsBefore < delays.size() ? now.plus(delays.get(attemptsBefore)) : null;
    }

    /** Ends the send when no email is left to send. Returns whether it ended. */
    private boolean finishIfDone(UUID jobId, Instant now) {
        SendJob job = jobs.findById(jobId).orElseThrow();
        if (!job.open()) {
            return true;
        }
        Map<MessageStatus, Long> counts = sending.counts(jobId);
        long open = counts.getOrDefault(MessageStatus.QUEUED, 0L)
                + counts.getOrDefault(MessageStatus.SENDING, 0L)
                + counts.getOrDefault(MessageStatus.DEFERRED, 0L);
        if (open > 0) {
            // only emails waiting to be tried again are left: step aside until the first is due, so other
            // sends go on meanwhile
            long waiting =
                    counts.getOrDefault(MessageStatus.QUEUED, 0L) + counts.getOrDefault(MessageStatus.SENDING, 0L);
            Instant next = waiting > 0 ? null : messages.nextRetry(jobId);
            jobs.lock(jobId, next != null && next.isAfter(now) ? next : null);
            return false;
        }
        long sent = counts.getOrDefault(MessageStatus.SENT, 0L);
        String reason = sent == 0 ? "No email could be sent; see the sending log for each recipient's error" : null;
        job.finish(sent == 0 ? JobStatus.FAILED : JobStatus.SENT, reason, now);
        jobs.saveAndFlush(job);
        sending.publish(job, reason);
        jobs.saveAndFlush(job);
        LOG.info("Send {} of campaign {} ended: {} sent", jobId, job.getCampaignId(), sent);
        return true;
    }

    /** Gives up a send: its open emails fail with the reason. */
    private void failOpen(SendJob job, String reason) {
        Instant now = Instant.now(clock);
        SendJob fresh = jobs.findById(job.getId()).orElseThrow();
        // everything not finished: queued, deferred to any time, or reserved
        List<UUID> open = messages.due(fresh.getId(), now.plus(Duration.ofDays(36_500)), Integer.MAX_VALUE);
        for (SendMessage m : messages.findAllById(open)) {
            m.refused(null, MessageStatus.FAILED, reason, now);
            messages.save(m);
        }
        messages.flush();
        sending.fail(fresh, reason);
    }

    private static String domainOf(String email) {
        int at = email == null ? -1 : email.lastIndexOf('@');
        return at < 0 ? "mailpilot.local" : email.substring(at + 1);
    }
}
