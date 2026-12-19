package com.mailpilot.delivery.reply.application;

import com.mailpilot.delivery.reply.application.ReplyParser.Attachment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the replies pages show. */
public final class ReplyViews {

    private ReplyViews() {}

    /** One reply in the inbox list. */
    public record ReplyRow(
            UUID id,
            String fromEmail,
            String fromName,
            String subject,
            String snippet,
            UUID campaignId,
            String campaignName,
            UUID contactId,
            UUID mailboxId,
            String mailboxName,
            boolean autoReply,
            boolean hasAttachments,
            Instant receivedAt,
            boolean read) {}

    /**
     * One reply, to read. {@code html} is shown only in a sandboxed frame. {@code answered}: the email it
     * answers (its subject and when it was sent).
     */
    public record ReplyDetail(
            ReplyRow reply,
            String text,
            String html,
            List<Attachment> attachments,
            boolean tooLarge,
            String matchedBy,
            String mailboxAddress,
            String answeredSubject,
            Instant answeredAt) {}

    /** Unread replies, for the menu badge. */
    public record ReplySummary(long unread) {}

    /** A choice in the inbox filters. */
    public record Option(UUID id, String name, long replies) {}

    /** The inbox filters: mailboxes and campaigns that have replies the caller may see. */
    public record Filters(List<Option> mailboxes, List<Option> campaigns) {}
}
