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
     * answers (its subject and when it was sent). {@code matchedBy}: HEADER, SUBJECT, ADDRESS or MANUAL.
     * {@code answers}: what people sent back from MailPilot, oldest first. {@code to}, {@code cc}: who the
     * reply was addressed to (empty: not known); {@code replyAll}: who Reply all answers.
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
            Instant answeredAt,
            List<AnswerView> answers,
            List<String> to,
            List<String> cc,
            ReplyAll replyAll) {}

    /** The person who replied and everyone else on the reply, without our own addresses. */
    public record ReplyAll(List<String> to, List<String> cc) {}

    /** An email template used in an answer: its style sheet and its body, filled in for the contact. */
    public record Design(String css, String html) {}

    /** The HTML document of the template to use. */
    public record TemplateInput(String html) {}

    /**
     * An answer sent from MailPilot. {@code toEmail}, {@code cc}, {@code bcc}: addresses separated by commas
     * (null: none). {@code html}: the cleaned formatted text, without the quoted reply. {@code status}: SENT or
     * FAILED.
     */
    public record AnswerView(
            UUID id,
            String fromEmail,
            String toEmail,
            String cc,
            String bcc,
            String subject,
            String text,
            String html,
            String status,
            String error,
            String sentByName,
            Instant sentAt) {}

    /**
     * What to send back. {@code to}: null means the person who replied. An empty subject means "Re: " and the
     * reply's. {@code html} from the editor (cleaned before sending), else {@code text}. {@code design}: a template shown below it, as changed in the
     * editor (cleaned too).
     */
    public record AnswerInput(
            List<String> to,
            List<String> cc,
            List<String> bcc,
            String subject,
            String html,
            String text,
            Design design) {}

    /** A campaign email sent to the person who replied: the reply can be moved to answer it. */
    public record Candidate(
            UUID messageId, UUID campaignId, String campaignName, String subject, Instant sentAt, boolean current) {}

    /** Which email the reply answers, chosen by a person. */
    public record ReassignInput(UUID messageId) {}

    /** Unread replies, for the menu badge. */
    public record ReplySummary(long unread) {}

    /** A choice in the inbox filters. */
    public record Option(UUID id, String name, long replies) {}

    /**
     * A sender mailbox, for the folder list: its address (sign-in name), the replies from people in it and how
     * many of those the caller has not opened.
     */
    public record MailboxOption(UUID id, String name, String address, long replies, long unread) {}

    /**
     * The inbox filters: mailboxes (every one for those who see all replies, else those with replies the caller
     * may see) and campaigns that have replies; {@code automatic}: how many automatic replies there are.
     */
    public record Filters(List<MailboxOption> mailboxes, List<Option> campaigns, long automatic) {}
}
