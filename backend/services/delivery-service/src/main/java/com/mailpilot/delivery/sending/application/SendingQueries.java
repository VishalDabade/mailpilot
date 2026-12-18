package com.mailpilot.delivery.sending.application;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.provider.domain.EmailProviderRepository;
import com.mailpilot.delivery.sending.application.SendingViews.MessageView;
import com.mailpilot.delivery.sending.application.SendingViews.SendView;
import com.mailpilot.delivery.sending.domain.MessageStatus;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.sending.domain.SendMessage;
import com.mailpilot.delivery.sending.domain.SendMessageRepository;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * How a campaign's send goes and its log (D-04), for the campaign page. A role that gives campaigns for
 * one's own campaigns only (OWN) sees only the sends of those.
 */
@Service
public class SendingQueries {

    static final String CAMPAIGN_VIEW = "campaign.campaign.view";

    private final SendJobRepository jobs;
    private final SendMessageRepository messages;
    private final EmailProviderRepository providers;
    private final SendingService sending;

    public SendingQueries(
            SendJobRepository jobs,
            SendMessageRepository messages,
            EmailProviderRepository providers,
            SendingService sending) {
        this.jobs = jobs;
        this.messages = messages;
        this.providers = providers;
        this.sending = sending;
    }

    @Transactional(readOnly = true)
    public SendView send(UUID campaignId) {
        SendJob j = job(campaignId);
        Map<MessageStatus, Long> c = sending.counts(j.getId());
        String provider = j.getProviderId() == null
                ? null
                : providers.findById(j.getProviderId()).map(p -> p.getName()).orElse(null);
        return new SendView(
                j.getId(),
                j.getCampaignId(),
                j.getStatus().name(),
                j.getFromEmail(),
                j.getFromName(),
                provider,
                j.getRecipientsTotal() != null ? j.getRecipientsTotal() : j.getRecipientsReceived(),
                c.getOrDefault(MessageStatus.QUEUED, 0L) + c.getOrDefault(MessageStatus.SENDING, 0L),
                c.getOrDefault(MessageStatus.SENT, 0L),
                c.getOrDefault(MessageStatus.DEFERRED, 0L),
                c.getOrDefault(MessageStatus.FAILED, 0L),
                c.getOrDefault(MessageStatus.BOUNCED, 0L),
                c.getOrDefault(MessageStatus.COMPLAINED, 0L),
                c.getOrDefault(MessageStatus.CANCELLED, 0L),
                j.getCreatedAt(),
                j.getStartedAt(),
                j.getFinishedAt(),
                j.getFailureReason());
    }

    /** The log, last changed first; {@code status} one of the message statuses, {@code q} part of an address. */
    @Transactional(readOnly = true)
    public Page<MessageView> log(UUID campaignId, String status, String q, int page, int size) {
        SendJob j = job(campaignId);
        String st = null;
        if (status != null && !status.isBlank()) {
            st = MessageStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)).name();
        }
        String like = q == null || q.isBlank()
                ? null
                : "%"
                        + q.trim()
                                .toLowerCase(Locale.ROOT)
                                .replace("\\", "\\\\")
                                .replace("%", "\\%")
                                .replace("_", "\\_")
                        + "%";
        return messages.log(j.getId(), st, like, PageRequest.of(page, size)).map(SendingQueries::view);
    }

    /** The campaign's latest send, if the caller may see it (T-02). */
    @Transactional(readOnly = true)
    public UUID visibleJobId(UUID campaignId) {
        return job(campaignId).getId();
    }

    /** Emails of the send accepted by the provider (bounced or complained later included). */
    @Transactional(readOnly = true)
    public long sentCount(UUID jobId) {
        Map<MessageStatus, Long> c = sending.counts(jobId);
        return c.getOrDefault(MessageStatus.SENT, 0L) + c.getOrDefault(MessageStatus.COMPLAINED, 0L);
    }

    private SendJob job(UUID campaignId) {
        SendJob j = jobs.findFirstByCampaignIdOrderByCreatedAtDesc(campaignId)
                .orElseThrow(() -> NotFoundException.of("Send"));
        MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(CAMPAIGN_VIEW))
                .map(MailPilotPrincipal::userId)
                .ifPresent(me -> {
                    if (!me.equals(j.getOwnerId())) {
                        throw NotFoundException.of("Send");
                    }
                });
        return j;
    }

    private static MessageView view(SendMessage m) {
        return new MessageView(
                m.getId(),
                m.getEmail(),
                m.getStatus().name(),
                m.getAttempts(),
                m.getSentAt(),
                m.getStatus() == MessageStatus.DEFERRED ? m.getNextAttemptAt() : null,
                m.getLastError(),
                m.getSmtpReply(),
                m.getUpdatedAt(),
                m.getOpenedAt(),
                m.getOpens(),
                m.getClickedAt(),
                m.getClicks());
    }
}
