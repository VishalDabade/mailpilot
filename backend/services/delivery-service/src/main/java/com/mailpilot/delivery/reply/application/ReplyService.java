package com.mailpilot.delivery.reply.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.delivery.reply.application.ReplyMatcher.Answered;
import com.mailpilot.delivery.reply.application.ReplyMatcher.Match;
import com.mailpilot.delivery.reply.application.ReplyParser.Attachment;
import com.mailpilot.delivery.reply.application.ReplyParser.Parsed;
import com.mailpilot.delivery.reply.application.ReplyViews.AnswerView;
import com.mailpilot.delivery.reply.application.ReplyViews.Candidate;
import com.mailpilot.delivery.reply.application.ReplyViews.Filters;
import com.mailpilot.delivery.reply.application.ReplyViews.MailboxOption;
import com.mailpilot.delivery.reply.application.ReplyViews.Option;
import com.mailpilot.delivery.reply.application.ReplyViews.ReassignInput;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyAll;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyDetail;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyRow;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplySummary;
import com.mailpilot.delivery.tracking.application.TrackingEvents;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replies to campaign emails, found in the bounce mailboxes (the From addresses' inboxes). An email is kept
 * only when it answers an email MailPilot sent (see {@link ReplyMatcher}); everything else in the mailbox is
 * never copied.
 *
 * <p>Replies belong to the campaign's owner: with {@code campaign.reply.view} on OWN, only replies to one's
 * own campaigns are seen, and any other is "not found". Read or unread is each person's own.
 */
@Service
public class ReplyService {

    public static final String VIEW = "campaign.reply.view";
    static final String REPLIED_KIND = "campaign.replied";

    private static final String ROW =
            """
            select r.id, r.from_email, r.from_name, r.subject, r.snippet, r.campaign_id, j.campaign_name,
                   r.contact_id, r.mailbox_id, b.name as mailbox_name, r.auto_reply,
                   jsonb_array_length(r.attachments) > 0 as has_attachments, r.received_at,
                   exists (select 1 from reply_read x where x.reply_id = r.id and x.user_id = :me) as is_read
            from reply r
            join send_job j on j.id = r.job_id
            join bounce_mailbox b on b.id = r.mailbox_id
            """;
    private static final String MINE = "(cast(:owner as uuid) is null or r.owner_id = cast(:owner as uuid))";

    private static final String UNREAD =
            " and not exists (select 1 from reply_read x where x.reply_id = r.id and x.user_id = :me)";

    private final NamedParameterJdbcTemplate jdbc;
    private final ReplyMatcher matcher;
    private final EventPublisher publisher;
    private final Notifier notifier;
    private final ObjectMapper json;
    private final Clock clock;

    public ReplyService(
            NamedParameterJdbcTemplate jdbc,
            ReplyMatcher matcher,
            EventPublisher publisher,
            Notifier notifier,
            ObjectMapper json,
            Clock clock) {
        this.jdbc = jdbc;
        this.matcher = matcher;
        this.publisher = publisher;
        this.notifier = notifier;
        this.json = json;
        this.clock = clock;
    }

    // ---- reading the mailbox

    /**
     * Keeps the email when it is a reply to one MailPilot sent (see {@link ReplyMatcher}). Returns whether it
     * was kept now (false for other emails and for replies already kept). A person's reply (not an automatic
     * one) goes on the contact's timeline.
     *
     * @param mailboxAddress the mailbox's sign-in name (usually the From address replies come back to)
     * @param headersOnly the email was too large to keep whole: {@code raw} holds its headers and text only
     */
    @Transactional
    public boolean record(
            UUID mailboxId, String mailboxAddress, long uid, byte[] raw, Instant receivedAt, boolean headersOnly) {
        Optional<Parsed> parsed = ReplyParser.parse(raw, uid);
        if (parsed.isEmpty()) {
            return false;
        }
        Parsed p = parsed.get();
        String box = mailboxAddress == null ? "" : mailboxAddress.trim().toLowerCase(Locale.ROOT);
        if (p.fromDaemon() || p.fromEmail().equals(box)) {
            return false;
        }
        Instant received = receivedAt == null ? Instant.now(clock) : receivedAt;
        Optional<Match> match = matcher.match(p.answers(), p.fromEmail(), p.subject(), box, received);
        if (match.isEmpty()) {
            return false;
        }
        Answered a = match.get().answered();
        MapSqlParameterSource args = new MapSqlParameterSource()
                .addValue("id", UuidV7.generate())
                .addValue("mailbox", mailboxId)
                .addValue("uid", uid)
                .addValue("headerId", p.headerId())
                .addValue("message", a.messageId())
                .addValue("job", a.jobId())
                .addValue("campaign", a.campaignId())
                .addValue("owner", a.ownerId())
                .addValue("contact", a.contactId())
                .addValue("matchedBy", match.get().by())
                .addValue("fromEmail", p.fromEmail())
                .addValue("fromName", p.fromName())
                .addValue("subject", p.subject())
                .addValue("snippet", p.snippet())
                .addValue("text", noNul(p.text()))
                .addValue("html", noNul(p.html()))
                .addValue("attachments", attachmentsJson(p.attachments()))
                .addValue("auto", p.autoReply())
                .addValue("tooLarge", headersOnly)
                .addValue("to", String.join(", ", p.to()))
                .addValue("cc", String.join(", ", p.cc()))
                .addValue("received", Timestamp.from(received))
                .addValue("now", Timestamp.from(Instant.now(clock)));
        boolean kept = jdbc.update(
                        """
                        insert into reply (id, mailbox_id, uid, header_id, message_id, job_id, campaign_id, owner_id,
                                           contact_id, matched_by, from_email, from_name, subject, snippet, text_body,
                                           html_body, attachments, auto_reply, too_large, to_emails, cc_emails,
                                           received_at, created_at)
                        values (:id, :mailbox, :uid, :headerId, :message, :job, :campaign, :owner, :contact,
                                :matchedBy, :fromEmail, :fromName, :subject, :snippet, :text, :html,
                                cast(:attachments as jsonb), :auto, :tooLarge, :to, :cc, :received, :now)
                        on conflict (mailbox_id, header_id) do nothing
                        """,
                        args)
                > 0;
        if (!kept) {
            // kept before MailPilot read who else it was addressed to
            jdbc.update(
                    "update reply set to_emails = :to, cc_emails = :cc"
                            + " where mailbox_id = :mailbox and header_id = :headerId and to_emails is null",
                    args);
        }
        if (kept && !p.autoReply() && a.contactId() != null) {
            publisher.publish(
                    TrackingEvents.ENGAGED,
                    "contact/" + a.contactId(),
                    new TrackingEvents.Engaged(
                            a.contactId(),
                            a.campaignId(),
                            a.campaignName(),
                            a.messageId(),
                            "REPLY",
                            null,
                            null,
                            null,
                            received,
                            p.subject()));
        }
        return kept;
    }

    /**
     * Tells each campaign owner, in the app, about the replies (automatic ones left out) a mailbox read kept
     * since {@code since}: one notice per campaign.
     */
    @Transactional
    public void tellOwners(UUID mailboxId, Instant since) {
        record Fresh(UUID owner, UUID campaign, String name, long count, String latest) {}
        List<Fresh> fresh = jdbc.query(
                """
                select r.owner_id, r.campaign_id, max(j.campaign_name) as name, count(*) as n,
                       (array_agg(coalesce(nullif(r.from_name, ''), r.from_email) order by r.received_at desc))[1]
                         as latest
                from reply r join send_job j on j.id = r.job_id
                where r.mailbox_id = :mailbox and r.created_at >= :since and not r.auto_reply
                  and r.owner_id is not null
                group by r.owner_id, r.campaign_id
                """,
                new MapSqlParameterSource("mailbox", mailboxId).addValue("since", Timestamp.from(since)),
                (rs, i) -> new Fresh(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getLong(4),
                        rs.getString(5)));
        for (Fresh f : fresh) {
            notifier.notify(
                    REPLIED_KIND,
                    new Recipient(f.owner(), null, null),
                    Map.of(
                            "count", Long.toString(f.count()),
                            "replies", f.count() == 1 ? "reply" : "replies",
                            "campaign", f.name() == null ? "your campaign" : f.name(),
                            "from", f.latest() == null ? "" : f.latest()),
                    "/replies?campaignId=" + f.campaign());
        }
    }

    // ---- the inbox

    /**
     * Replies, latest first.
     *
     * @param unread only those the caller has not opened yet
     * @param automatic false: leave out out-of-office and other automatic answers
     * @param autoOnly only automatic answers (the "Other" tab)
     */
    @Transactional(readOnly = true)
    public Page<ReplyRow> list(
            String q,
            UUID mailboxId,
            UUID campaignId,
            boolean unread,
            boolean automatic,
            boolean autoOnly,
            int page,
            int size) {
        StringBuilder where = new StringBuilder(" where " + MINE);
        MapSqlParameterSource args = scope();
        if (q != null && !q.isBlank()) {
            String like = "%"
                    + q.trim()
                            .toLowerCase(Locale.ROOT)
                            .replace("\\", "\\\\")
                            .replace("%", "\\%")
                            .replace("_", "\\_")
                    + "%";
            where.append(" and (lower(r.from_email) like :q or lower(coalesce(r.from_name, '')) like :q"
                    + " or lower(coalesce(r.subject, '')) like :q or lower(coalesce(r.snippet, '')) like :q"
                    + " or lower(j.campaign_name) like :q)");
            args.addValue("q", like);
        }
        if (mailboxId != null) {
            where.append(" and r.mailbox_id = :mailbox");
            args.addValue("mailbox", mailboxId);
        }
        if (campaignId != null) {
            where.append(" and r.campaign_id = :campaign");
            args.addValue("campaign", campaignId);
        }
        if (unread) {
            where.append(UNREAD);
        }
        if (autoOnly) {
            where.append(" and r.auto_reply");
        } else if (!automatic) {
            where.append(" and not r.auto_reply");
        }
        Long total = jdbc.queryForObject(
                "select count(*) from reply r join send_job j on j.id = r.job_id" + where, args, Long.class);
        args.addValue("limit", size).addValue("offset", (long) page * size);
        List<ReplyRow> rows = jdbc.query(
                ROW + where + " order by r.received_at desc, r.id desc limit :limit offset :offset",
                args,
                ReplyService::row);
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    /** The replies to one sent campaign email, oldest first, as the caller may see them. */
    @Transactional(readOnly = true)
    public List<ReplyRow> toMessage(UUID messageId) {
        return jdbc.query(
                ROW + " where r.message_id = :message and " + MINE + " order by r.received_at, r.id",
                scope().addValue("message", messageId),
                ReplyService::row);
    }

    /** The sent campaign email a reply answers; "not found" when the caller may not see the reply. */
    @Transactional(readOnly = true)
    public UUID answeredMessage(UUID replyId) {
        List<UUID> found = jdbc.queryForList(
                "select r.message_id from reply r where r.id = :id and " + MINE,
                scope().addValue("id", replyId),
                UUID.class);
        return found.stream().findFirst().orElseThrow(() -> NotFoundException.of("Reply"));
    }

    @Transactional(readOnly = true)
    public ReplyDetail get(UUID id) {
        MapSqlParameterSource args = scope().addValue("id", id);
        List<AnswerView> answers = answers(id);
        Set<String> ours = new HashSet<>(
                jdbc.queryForList("select lower(email) from sender", new MapSqlParameterSource(), String.class));
        List<ReplyDetail> found = jdbc.query(
                """
                select r.id, r.from_email, r.from_name, r.subject, r.snippet, r.campaign_id, j.campaign_name,
                       r.contact_id, r.mailbox_id, b.name as mailbox_name, r.auto_reply,
                       jsonb_array_length(r.attachments) > 0 as has_attachments, r.received_at,
                       exists (select 1 from reply_read x where x.reply_id = r.id and x.user_id = :me) as is_read,
                       r.text_body, r.html_body, r.attachments, r.too_large, r.matched_by, b.username,
                       j.subject as answered_subject, m.sent_at, r.to_emails, r.cc_emails,
                       lower(j.from_email) as campaign_from
                from reply r
                join send_job j on j.id = r.job_id
                join bounce_mailbox b on b.id = r.mailbox_id
                join send_message m on m.id = r.message_id
                where r.id = :id and """
                        + MINE,
                args,
                (rs, i) -> {
                    List<String> to = split(rs.getString("to_emails"));
                    List<String> cc = split(rs.getString("cc_emails"));
                    ours.add(rs.getString("username").toLowerCase(Locale.ROOT));
                    ours.add(String.valueOf(rs.getString("campaign_from")));
                    return new ReplyDetail(
                            row(rs, i),
                            rs.getString("text_body"),
                            rs.getString("html_body"),
                            attachments(rs.getString("attachments")),
                            rs.getBoolean("too_large"),
                            rs.getString("matched_by"),
                            rs.getString("username"),
                            rs.getString("answered_subject"),
                            instant(rs.getTimestamp("sent_at")),
                            answers,
                            to,
                            cc,
                            replyAll(rs.getString("from_email"), to, cc, ours));
                });
        return found.stream().findFirst().orElseThrow(() -> NotFoundException.of("Reply"));
    }

    /** Who Reply all answers: the sender and the other To addresses, then the Cc ones; each once, never us. */
    static ReplyAll replyAll(String from, List<String> to, List<String> cc, Set<String> ours) {
        Set<String> seen = new HashSet<>(ours);
        List<String> all = new ArrayList<>(List.of(from));
        seen.add(from.toLowerCase(Locale.ROOT));
        to.stream().filter(a -> seen.add(a.toLowerCase(Locale.ROOT))).forEach(all::add);
        return new ReplyAll(
                all,
                cc.stream().filter(a -> seen.add(a.toLowerCase(Locale.ROOT))).toList());
    }

    private static List<String> split(String addresses) {
        return addresses == null || addresses.isBlank() ? List.of() : List.of(addresses.split(", "));
    }

    private List<AnswerView> answers(UUID replyId) {
        return jdbc.query(
                """
                select id, from_email, to_email, cc_emails, bcc_emails, subject, text_body, html_body, status, error,
                       sent_by_name, sent_at
                from reply_answer where reply_id = :id order by sent_at, id
                """,
                new MapSqlParameterSource("id", replyId),
                (rs, i) -> new AnswerView(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getString(7),
                        rs.getString(8),
                        rs.getString(9),
                        rs.getString(10),
                        rs.getString(11),
                        instant(rs.getTimestamp(12))));
    }

    /** Marks it read (opened) or unread again, for the caller only. */
    @Transactional
    public ReplyRow markRead(UUID id, boolean read) {
        get(id);
        MapSqlParameterSource args = scope().addValue("id", id).addValue("now", Timestamp.from(Instant.now(clock)));
        if (args.getValue("me") != null) {
            jdbc.update(
                    read
                            ? "insert into reply_read (reply_id, user_id, read_at) values (:id, :me, :now)"
                                    + " on conflict do nothing"
                            : "delete from reply_read where reply_id = :id and user_id = :me",
                    args);
        }
        return get(id).reply();
    }

    // ---- which email it answers

    /** Campaign emails sent to the person who replied, that the reply can be moved to. */
    @Transactional(readOnly = true)
    public List<Candidate> candidates(UUID id) {
        ReplyDetail d = get(id);
        return matcher.candidates(d.reply().fromEmail(), owner().orElse(null), messageOf(id));
    }

    /**
     * Moves the reply to another email sent to the same address: its campaign, owner and contact follow.
     * With OWN scope, only to one's own campaigns.
     */
    @Transactional
    public ReplyDetail reassign(UUID id, ReassignInput in) {
        ReplyDetail d = get(id);
        if (in == null || in.messageId() == null) {
            throw new BusinessRuleException("MESSAGE_REQUIRED", "Choose the campaign email it answers");
        }
        Answered a = matcher.sentTo(in.messageId(), d.reply().fromEmail(), owner().orElse(null))
                .orElseThrow(() -> new BusinessRuleException(
                        "NOT_SENT_TO_SENDER",
                        "Choose a campaign email sent to " + d.reply().fromEmail()));
        jdbc.update(
                """
                update reply set message_id = :message, job_id = :job, campaign_id = :campaign, owner_id = :owner,
                                 contact_id = :contact, matched_by = 'MANUAL'
                where id = :id
                """,
                new MapSqlParameterSource("id", id)
                        .addValue("message", a.messageId())
                        .addValue("job", a.jobId())
                        .addValue("campaign", a.campaignId())
                        .addValue("owner", a.ownerId())
                        .addValue("contact", a.contactId()));
        return get(id);
    }

    private UUID messageOf(UUID id) {
        return jdbc.queryForObject(
                "select message_id from reply where id = :id", new MapSqlParameterSource("id", id), UUID.class);
    }

    @Transactional(readOnly = true)
    public ReplySummary summary() {
        Long unread = jdbc.queryForObject(
                "select count(*) from reply r where not r.auto_reply and " + MINE + UNREAD, scope(), Long.class);
        return new ReplySummary(unread == null ? 0 : unread);
    }

    @Transactional(readOnly = true)
    public Filters filters() {
        MapSqlParameterSource args = scope();
        List<MailboxOption> mailboxes = jdbc.query(
                """
                select b.id, b.name, b.username,
                       count(r.id) filter (where not r.auto_reply) as replies,
                       count(r.id) filter (where not r.auto_reply and not exists (
                           select 1 from reply_read x where x.reply_id = r.id and x.user_id = :me)) as unread
                from bounce_mailbox b
                left join reply r on r.mailbox_id = b.id
                     and (cast(:owner as uuid) is null or r.owner_id = cast(:owner as uuid))
                where b.deleted_at is null
                group by b.id, b.name, b.username
                having cast(:owner as uuid) is null or count(r.id) > 0
                order by b.name
                """,
                args,
                (rs, i) -> new MailboxOption(
                        rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5)));
        Long automatic =
                jdbc.queryForObject("select count(*) from reply r where r.auto_reply and " + MINE, args, Long.class);
        List<Option> campaigns = jdbc.query(
                "select r.campaign_id, max(j.campaign_name), count(*) from reply r join send_job j on j.id = r.job_id"
                        + " where " + MINE
                        + " group by r.campaign_id order by max(r.received_at) desc limit 200",
                args,
                (rs, i) -> new Option(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)));
        return new Filters(mailboxes, campaigns, automatic == null ? 0 : automatic);
    }

    private static Optional<UUID> owner() {
        return MailPilotSecurity.ownerLimit(VIEW);
    }

    /** The caller's owner limit ({@code :owner}) and id ({@code :me}, for their read state). */
    private static MapSqlParameterSource scope() {
        return new MapSqlParameterSource("owner", owner().orElse(null))
                .addValue(
                        "me",
                        MailPilotSecurity.currentUser()
                                .map(MailPilotPrincipal::userId)
                                .orElse(null));
    }

    private static ReplyRow row(ResultSet rs, int i) throws SQLException {
        return new ReplyRow(
                rs.getObject("id", UUID.class),
                rs.getString("from_email"),
                rs.getString("from_name"),
                rs.getString("subject"),
                rs.getString("snippet"),
                rs.getObject("campaign_id", UUID.class),
                rs.getString("campaign_name"),
                rs.getObject("contact_id", UUID.class),
                rs.getObject("mailbox_id", UUID.class),
                rs.getString("mailbox_name"),
                rs.getBoolean("auto_reply"),
                rs.getBoolean("has_attachments"),
                instant(rs.getTimestamp("received_at")),
                rs.getBoolean("is_read"));
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private String attachmentsJson(List<Attachment> list) {
        try {
            return json.writeValueAsString(list);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private List<Attachment> attachments(String raw) {
        try {
            return raw == null ? List.of() : json.readValue(raw, new TypeReference<List<Attachment>>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    /** PostgreSQL text cannot hold NUL characters. */
    private static String noNul(String s) {
        return s == null ? null : s.replace("\u0000", "");
    }
}
