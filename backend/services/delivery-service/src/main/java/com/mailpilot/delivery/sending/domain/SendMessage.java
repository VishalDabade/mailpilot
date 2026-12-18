package com.mailpilot.delivery.sending.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One recipient's email in a send, and its log: status, tries, the provider's answer. */
@Entity
@Table(name = "send_message")
public class SendMessage {

    @Id
    private UUID id;

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(name = "contact_id", nullable = false, updatable = false)
    private UUID contactId;

    @Column(nullable = false, length = 320, updatable = false)
    private String email;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb", updatable = false)
    private String data;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private MessageStatus status = MessageStatus.QUEUED;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "provider_id")
    private UUID providerId;

    @Column(name = "message_id", length = 300)
    private String messageId;

    @Column(name = "smtp_reply", length = 500)
    private String smtpReply;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Kept by tracking (T-02), never by this entity. */
    @Column(name = "opened_at", insertable = false, updatable = false)
    private Instant openedAt;

    @Column(insertable = false, updatable = false)
    private Integer opens;

    @Column(name = "clicked_at", insertable = false, updatable = false)
    private Instant clickedAt;

    @Column(insertable = false, updatable = false)
    private Integer clicks;

    protected SendMessage() {}

    public static SendMessage queued(UUID jobId, UUID contactId, String email, String data, Instant now) {
        SendMessage m = new SendMessage();
        m.id = UuidV7.generate();
        m.jobId = jobId;
        m.contactId = contactId;
        m.email = email;
        m.data = data;
        m.nextAttemptAt = now;
        m.updatedAt = now;
        return m;
    }

    public void sent(UUID provider, String newMessageId, String reply, Instant now) {
        status = MessageStatus.SENT;
        attempts++;
        providerId = provider;
        messageId = newMessageId;
        smtpReply = cut(reply);
        lastError = null;
        sentAt = now;
        lockedUntil = null;
        updatedAt = now;
    }

    /** A temporary refusal: tried again at {@code next}, or given up when {@code next} is null. */
    public void deferred(UUID provider, String error, Instant next, Instant now) {
        attempts++;
        providerId = provider;
        lastError = cut(error);
        lockedUntil = null;
        updatedAt = now;
        if (next == null) {
            status = MessageStatus.FAILED;
        } else {
            status = MessageStatus.DEFERRED;
            nextAttemptAt = next;
        }
    }

    /** Refused for good: BOUNCED when the address was refused, FAILED otherwise. */
    public void refused(UUID provider, MessageStatus end, String error, Instant now) {
        attempts++;
        providerId = provider;
        status = end;
        lastError = cut(error);
        lockedUntil = null;
        updatedAt = now;
    }

    /** Accepted, then reported bounced by the receiving server (T-01). Only a sent email changes. */
    public void bouncedLater(String why, Instant now) {
        if (status == MessageStatus.SENT) {
            status = MessageStatus.BOUNCED;
            lastError = cut(why == null ? "Bounced" : why);
            updatedAt = now;
        }
    }

    /** Delivered, then marked as spam by the person (T-01). */
    public void complained(Instant now) {
        if (status == MessageStatus.SENT || status == MessageStatus.BOUNCED) {
            status = MessageStatus.COMPLAINED;
            lastError = "Marked as spam";
            updatedAt = now;
        }
    }

    /** Its send was cancelled before it went out. */
    public void cancelled(String why, Instant now) {
        status = MessageStatus.CANCELLED;
        lastError = cut(why);
        lockedUntil = null;
        updatedAt = now;
    }

    private static String cut(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }

    public UUID getId() {
        return id;
    }

    public UUID getProviderId() {
        return providerId;
    }

    public UUID getJobId() {
        return jobId;
    }

    public UUID getContactId() {
        return contactId;
    }

    public String getEmail() {
        return email;
    }

    public String getData() {
        return data;
    }

    public MessageStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public String getSmtpReply() {
        return smtpReply;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public int getOpens() {
        return opens == null ? 0 : opens;
    }

    public Instant getClickedAt() {
        return clickedAt;
    }

    public int getClicks() {
        return clicks == null ? 0 : clicks;
    }
}
