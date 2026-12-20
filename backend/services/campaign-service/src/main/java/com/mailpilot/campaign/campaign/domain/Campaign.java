package com.mailpilot.campaign.campaign.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A campaign (D-03): one email to lists, groups and segments, built section by section. Its email is its own
 * copy in content-service ({@code contentId}), so changing a template never changes it.
 */
@Entity
@Table(name = "campaign")
public class Campaign extends AuditedEntity {

    /** The From of the email: a delivery-service sender, with its address and name as shown when chosen. */
    public record From(UUID senderId, String name, String email, String replyTo) {}

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 1000)
    private String description;

    @Column(nullable = false, length = 20, updatable = false)
    private String type = "REGULAR";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampaignStatus status = CampaignStatus.DRAFT;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Audience recipients = Audience.NONE;

    @NotAudited
    @Column(name = "recipients_estimate")
    private Integer recipientsEstimate;

    @NotAudited
    @Column(name = "recipients_summary", length = 300)
    private String recipientsSummary;

    @Column(name = "sender_id")
    private UUID senderId;

    @Column(name = "from_name", length = 100)
    private String fromName;

    @Column(name = "from_email", length = 320)
    private String fromEmail;

    @Column(name = "reply_to", length = 320)
    private String replyTo;

    @Column(length = 300)
    private String subject;

    @Column(name = "preview_text", length = 300)
    private String previewText;

    @Column(name = "track_opens", nullable = false)
    private boolean trackOpens = true;

    @Column(name = "track_clicks", nullable = false)
    private boolean trackClicks = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "send_mode", nullable = false, length = 10)
    private SendMode sendMode = SendMode.NOW;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "time_zone", length = 64)
    private String timeZone;

    @Column(name = "content_id")
    private UUID contentId;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200, updatable = false)
    private String ownerName;

    @NotAudited
    @Column(name = "updated_by_name", nullable = false, length = 200)
    private String updatedByName;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @NotAudited
    @Column(name = "owner_email", length = 320, updatable = false)
    private String ownerEmail;

    // ---- sending (D-04)

    @NotAudited
    @Column(name = "send_id")
    private UUID sendId;

    @NotAudited
    @Column(name = "send_requested_at")
    private Instant sendRequestedAt;

    @NotAudited
    @Column(name = "sending_started_at")
    private Instant sendingStartedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @NotAudited
    @Column(name = "recipients_total")
    private Integer recipientsTotal;

    @NotAudited
    @Column(name = "sent_count")
    private Integer sentCount;

    @NotAudited
    @Column(name = "failed_count")
    private Integer failedCount;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    /** The OWN contact scope of whoever scheduled or sent it (null: all contacts). */
    @NotAudited
    @Column(name = "own_contacts_of")
    private UUID ownContactsOf;

    protected Campaign() {}

    public static Campaign create(String name, String actorName) {
        return create(name, actorName, null);
    }

    public static Campaign create(String name, String actorName, String actorEmail) {
        Campaign c = new Campaign();
        c.name = name;
        c.ownerName = actorName;
        c.ownerEmail = actorEmail;
        c.updatedByName = actorName;
        return c;
    }

    /** A new draft with everything of this one but its email (the caller copies that) and its schedule. */
    public Campaign copy(String newName, UUID newContentId, String actorName, String actorEmail) {
        Campaign c = create(newName, actorName, actorEmail);
        c.description = description;
        c.recipients = recipients;
        c.recipientsEstimate = recipientsEstimate;
        c.recipientsSummary = recipientsSummary;
        c.senderId = senderId;
        c.fromName = fromName;
        c.fromEmail = fromEmail;
        c.replyTo = replyTo;
        c.subject = subject;
        c.previewText = previewText;
        c.trackOpens = trackOpens;
        c.trackClicks = trackClicks;
        c.contentId = newContentId;
        return c;
    }

    public void touch(String actorName) {
        updatedByName = actorName;
    }

    public void setup(String newName, String newDescription) {
        name = newName;
        description = newDescription;
    }

    public void sendTo(Audience audience, Integer estimate, String summary) {
        recipients = audience;
        recipientsEstimate = estimate;
        recipientsSummary = summary;
    }

    public void from(From f) {
        senderId = f.senderId();
        fromName = f.name();
        fromEmail = f.email();
        replyTo = f.replyTo();
    }

    public void subject(String newSubject, String newPreviewText) {
        subject = newSubject;
        previewText = newPreviewText;
    }

    /** Open and click tracking (T-02). */
    public void tracking(boolean opens, boolean clicks) {
        trackOpens = opens;
        trackClicks = clicks;
    }

    public void sendTime(SendMode mode, Instant at, String zone) {
        sendMode = mode;
        scheduledAt = mode == SendMode.SCHEDULED ? at : null;
        timeZone = mode == SendMode.SCHEDULED ? zone : null;
    }

    public void content(UUID id) {
        contentId = id;
    }

    /** Waits for its scheduled time (D-06). */
    public void schedule(UUID ownContacts) {
        status = CampaignStatus.SCHEDULED;
        ownContactsOf = ownContacts;
    }

    /** Back to a draft that can be changed. */
    public void unschedule() {
        status = CampaignStatus.DRAFT;
    }

    /** Paused, sending again, or cancelled at the person's request (delivery-service confirms). */
    public void control(CampaignStatus newStatus) {
        status = newStatus;
    }

    public UUID getOwnContactsOf() {
        return ownContactsOf;
    }

    /** Send pressed: delivery-service takes it from here. */
    public void requestSend(UUID newSendId, Instant at) {
        status = CampaignStatus.PROCESSING;
        sendId = newSendId;
        sendRequestedAt = at;
        failureReason = null;
    }

    /**
     * What delivery-service reports.
     *
     * @return whether the status changed
     */
    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public boolean progress(
            CampaignStatus newStatus, Integer total, Integer sent, Integer failed, String reason, Instant at) {
        boolean changed = newStatus != status;
        if (newStatus == CampaignStatus.SENDING && sendingStartedAt == null) {
            sendingStartedAt = at;
        }
        if (newStatus == CampaignStatus.SENT
                || newStatus == CampaignStatus.FAILED
                || newStatus == CampaignStatus.CANCELLED) {
            sentAt = at;
        }
        status = newStatus;
        recipientsTotal = total;
        sentCount = sent;
        failedCount = failed;
        failureReason = reason;
        return changed;
    }

    public void archive(Instant at) {
        archivedAt = at;
    }

    public void restore() {
        archivedAt = null;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getType() {
        return type;
    }

    public CampaignStatus getStatus() {
        return status;
    }

    public Audience getRecipients() {
        return recipients == null ? Audience.NONE : recipients;
    }

    public Integer getRecipientsEstimate() {
        return recipientsEstimate;
    }

    public String getRecipientsSummary() {
        return recipientsSummary;
    }

    public From getFrom() {
        return new From(senderId, fromName, fromEmail, replyTo);
    }

    public String getSubject() {
        return subject;
    }

    public String getPreviewText() {
        return previewText;
    }

    public boolean isTrackOpens() {
        return trackOpens;
    }

    public boolean isTrackClicks() {
        return trackClicks;
    }

    public SendMode getSendMode() {
        return sendMode;
    }

    public Instant getScheduledAt() {
        return scheduledAt;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public UUID getContentId() {
        return contentId;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getUpdatedByName() {
        return updatedByName;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public UUID getSendId() {
        return sendId;
    }

    public Instant getSendRequestedAt() {
        return sendRequestedAt;
    }

    public Instant getSendingStartedAt() {
        return sendingStartedAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Integer getRecipientsTotal() {
        return recipientsTotal;
    }

    public Integer getSentCount() {
        return sentCount;
    }

    public Integer getFailedCount() {
        return failedCount;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
