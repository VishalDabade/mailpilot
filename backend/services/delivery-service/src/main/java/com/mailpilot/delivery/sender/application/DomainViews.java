package com.mailpilot.delivery.sender.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the domain and sender APIs return (never entities or keys). */
public final class DomainViews {

    private DomainViews() {}

    /**
     * One DNS record to add.
     *
     * @param key OWNERSHIP, DKIM, SPF or DMARC
     * @param host the full name, for example {@code _mailpilot.example.com}
     * @param value what to put in it; for SPF and DMARC a suggestion that keeps what is already there
     * @param required needed for the domain to be verified (SPF and DMARC are strongly advised)
     * @param ok the last check found it; null before the first check
     * @param found what the last check found (SPF and DMARC), or null
     * @param advice what to change, when it is not right
     */
    public record DnsRecordView(
            String key,
            String type,
            String host,
            String value,
            boolean required,
            Boolean ok,
            String found,
            String advice) {}

    /** A DNS record to add or change, ready to copy. */
    public record RecordToAdd(String type, String host, String value) {}

    /**
     * One thing that helps or hurts reaching the inbox.
     *
     * @param key SPF, DKIM, DMARC, ACCOUNT or PROVIDER
     * @param level OK, WARN or FAIL
     * @param record the record to add or change, when that fixes it
     * @param steps where to do it at the provider, when the fix is there
     */
    public record HealthItem(String key, String level, String title, String detail, RecordToAdd record, String steps) {}

    /**
     * Will this domain's emails reach the inbox, sent through the provider used now?
     *
     * @param verdict GOOD, AT_RISK, SPAM, NOT_CHECKED or NO_PROVIDER
     * @param providerChosen the provider was chosen for this domain (false: the default provider)
     */
    public record HealthView(
            String verdict,
            String summary,
            String providerName,
            String providerHost,
            boolean providerChosen,
            List<HealthItem> items) {}

    /**
     * @param senders how many senders use it
     * @param dkimSelector the provider's DKIM selector name typed for this domain, or null
     * @param providerId the email provider its emails go through; null: the default provider
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record DomainView(
            UUID id,
            String name,
            String status,
            List<DnsRecordView> records,
            String checkProblem,
            Instant lastCheckedAt,
            Instant verifiedAt,
            String addedByName,
            Instant createdAt,
            long senders,
            HealthView health,
            String dkimSelector,
            UUID providerId,
            TrackingHostView tracking,
            long version) {}

    /**
     * A domain's own tracking host (T-02).
     *
     * @param host for example track.example.com; null: links use MailPilot's own address
     * @param ok the CNAME to {@code target} was found; null: not checked yet
     * @param target what the host must be a CNAME to
     */
    public record TrackingHostView(String host, Boolean ok, String target) {}

    /**
     * @param domainId its sending domain, when that domain is added
     * @param domainName the domain of its address
     * @param domainStatus VERIFIED, PENDING, NEEDS_ATTENTION, or NOT_ADDED
     * @param canSend it may send: always while domain verification is optional, else when its domain is verified
     * @param warning why its emails may not arrive well with the provider used now, or null
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record SenderView(
            UUID id,
            String email,
            String name,
            String replyTo,
            UUID domainId,
            String domainName,
            String domainStatus,
            boolean canSend,
            boolean isDefault,
            String warning,
            long version) {}

    /** The From of an email: what a sender gives a test email (and later a campaign). */
    public record From(UUID senderId, String email, String name, String replyTo) {}
}
