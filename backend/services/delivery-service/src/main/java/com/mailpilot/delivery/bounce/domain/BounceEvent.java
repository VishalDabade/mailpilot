package com.mailpilot.delivery.bounce.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A bounce or complaint about one email (T-01). Kept as it came; only {@code suppressed} is set later. */
@Entity
@Table(name = "bounce_event")
public class BounceEvent {

    public enum Source {
        SMTP,
        MAILBOX,
        WEBHOOK
    }

    /** Which MailPilot email it is about, when known. */
    public record About(UUID messageId, UUID jobId, UUID campaignId, UUID providerId, String fromDomain) {

        public static final About UNKNOWN = new About(null, null, null, null, null);
    }

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 9, updatable = false)
    private BounceKind kind;

    @Column(nullable = false, length = 320, updatable = false)
    private String email;

    @Column(name = "message_id", updatable = false)
    private UUID messageId;

    @Column(name = "job_id", updatable = false)
    private UUID jobId;

    @Column(name = "campaign_id", updatable = false)
    private UUID campaignId;

    @Column(name = "provider_id", updatable = false)
    private UUID providerId;

    @Column(name = "from_domain", length = 253, updatable = false)
    private String fromDomain;

    @Column(name = "status_code", length = 12, updatable = false)
    private String statusCode;

    @Column(length = 1000, updatable = false)
    private String diagnostic;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 7, updatable = false)
    private Source source;

    @Column(name = "source_ref", nullable = false, length = 400, updatable = false)
    private String sourceRef;

    @Column(nullable = false)
    private boolean suppressed;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BounceEvent() {}

    // Checkstyle ParameterNumber: factory for a new record: one parameter per required column.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public static BounceEvent of(
            BounceKind kind,
            String email,
            About about,
            String statusCode,
            String diagnostic,
            Source source,
            String sourceRef,
            Instant occurredAt,
            Instant now) {
        BounceEvent e = new BounceEvent();
        e.id = UuidV7.generate();
        e.kind = kind;
        e.email = email;
        e.messageId = about.messageId();
        e.jobId = about.jobId();
        e.campaignId = about.campaignId();
        e.providerId = about.providerId();
        e.fromDomain = about.fromDomain();
        e.statusCode = cut(statusCode, 12);
        e.diagnostic = cut(diagnostic, 1000);
        e.source = source;
        e.sourceRef = cut(sourceRef, 400);
        e.occurredAt = occurredAt;
        e.createdAt = now;
        return e;
    }

    public void markSuppressed() {
        suppressed = true;
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    public UUID getId() {
        return id;
    }

    public BounceKind getKind() {
        return kind;
    }

    public String getEmail() {
        return email;
    }

    public UUID getMessageId() {
        return messageId;
    }

    public UUID getJobId() {
        return jobId;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public String getFromDomain() {
        return fromDomain;
    }

    public String getStatusCode() {
        return statusCode;
    }

    public String getDiagnostic() {
        return diagnostic;
    }

    public Source getSource() {
        return source;
    }

    public boolean isSuppressed() {
        return suppressed;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
