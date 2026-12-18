package com.mailpilot.delivery.sending.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One send of a campaign (D-04): its email, From, provider and progress. Changed by the system only. */
@Entity
@Table(name = "send_job")
public class SendJob {

    /** What the campaign asked for. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Request(
            UUID sendId,
            UUID campaignId,
            UUID ownerId,
            String campaignName,
            String subject,
            String previewText,
            UUID senderId,
            String fromEmail,
            String fromName,
            String replyTo,
            boolean trackOpens,
            boolean trackClicks) {}

    @Id
    private UUID id;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "owner_id", updatable = false)
    private UUID ownerId;

    @Column(name = "campaign_name", nullable = false, length = 200)
    private String campaignName;

    @Column(nullable = false, length = 300)
    private String subject;

    @Column(name = "preview_text", length = 300)
    private String previewText;

    @Column(name = "sender_id")
    private UUID senderId;

    @Column(name = "from_email", length = 320)
    private String fromEmail;

    @Column(name = "from_name", length = 100)
    private String fromName;

    @Column(name = "reply_to", length = 320)
    private String replyTo;

    @Column(name = "provider_id")
    private UUID providerId;

    @Column(columnDefinition = "text")
    private String html;

    @Column(name = "html_ready", nullable = false)
    private boolean htmlReady;

    @Column(name = "recipients_received", nullable = false)
    private int recipientsReceived;

    @Column(name = "recipients_total")
    private Integer recipientsTotal;

    @Column(name = "recipients_done", nullable = false)
    private boolean recipientsDone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private JobStatus status = JobStatus.WAITING;

    @Column(nullable = false)
    private int priority = 5;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "last_progress_at")
    private Instant lastProgressAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "track_opens", nullable = false, updatable = false)
    private boolean trackOpens;

    @Column(name = "track_clicks", nullable = false, updatable = false)
    private boolean trackClicks;

    protected SendJob() {}

    public static SendJob of(Request r, UUID providerId, Instant now) {
        SendJob j = new SendJob();
        j.id = r.sendId();
        j.campaignId = r.campaignId();
        j.ownerId = r.ownerId();
        j.campaignName = r.campaignName() == null ? "Campaign" : cut(r.campaignName(), 200);
        j.subject = r.subject() == null ? "" : cut(r.subject(), 300);
        j.previewText = r.previewText() == null ? null : cut(r.previewText(), 300);
        j.senderId = r.senderId();
        j.fromEmail = r.fromEmail();
        j.fromName = r.fromName();
        j.replyTo = r.replyTo();
        j.providerId = providerId;
        j.trackOpens = r.trackOpens();
        j.trackClicks = r.trackClicks();
        j.createdAt = now;
        return j;
    }

    public void useHtml(String newHtml) {
        html = newHtml;
        htmlReady = true;
    }

    public void received(int count) {
        recipientsReceived += count;
    }

    public void allReceived(int total) {
        recipientsTotal = total;
        recipientsDone = true;
    }

    /** Ready once both the email and every recipient are in. */
    public boolean readyIfComplete() {
        if (status == JobStatus.WAITING && htmlReady && recipientsDone) {
            status = JobStatus.READY;
            return true;
        }
        return false;
    }

    public void start(Instant now) {
        status = JobStatus.SENDING;
        startedAt = now;
    }

    public void finish(JobStatus end, String reason, Instant now) {
        status = end;
        failureReason = reason == null ? null : cut(reason, 500);
        finishedAt = now;
        lockedUntil = null;
    }

    /** Paused (D-06): the worker leaves it until it is resumed. */
    public boolean pause() {
        if (status == JobStatus.WAITING || status == JobStatus.READY || status == JobStatus.SENDING) {
            status = JobStatus.PAUSED;
            lockedUntil = null;
            return true;
        }
        return false;
    }

    /** Goes on where it stopped: sending when it had started, else ready or waiting. */
    public boolean resume() {
        if (status != JobStatus.PAUSED) {
            return false;
        }
        status = startedAt != null ? JobStatus.SENDING : JobStatus.WAITING;
        readyIfComplete();
        return true;
    }

    public void progressed(Instant now) {
        lastProgressAt = now;
    }

    /** Not ended: waiting, ready, sending or paused. */
    public boolean open() {
        return status == JobStatus.WAITING
                || status == JobStatus.READY
                || status == JobStatus.SENDING
                || status == JobStatus.PAUSED;
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    public UUID getId() {
        return id;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getCampaignName() {
        return campaignName;
    }

    public String getSubject() {
        return subject;
    }

    public String getPreviewText() {
        return previewText;
    }

    public UUID getSenderId() {
        return senderId;
    }

    public String getFromEmail() {
        return fromEmail;
    }

    public String getFromName() {
        return fromName;
    }

    public String getReplyTo() {
        return replyTo;
    }

    public UUID getProviderId() {
        return providerId;
    }

    public String getHtml() {
        return html;
    }

    public int getRecipientsReceived() {
        return recipientsReceived;
    }

    public Integer getRecipientsTotal() {
        return recipientsTotal;
    }

    public JobStatus getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getLastProgressAt() {
        return lastProgressAt;
    }

    public boolean isTrackOpens() {
        return trackOpens;
    }

    public boolean isTrackClicks() {
        return trackClicks;
    }
}
