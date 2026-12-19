package com.mailpilot.delivery.reply.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.delivery.reply.application.ReplyParser.Attachment;
import com.mailpilot.delivery.reply.application.ReplyParser.Parsed;
import com.mailpilot.delivery.reply.application.ReplyViews.Filters;
import com.mailpilot.delivery.reply.application.ReplyViews.Option;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyDetail;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyRow;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplySummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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
 * only when it answers an email MailPilot sent: named in its In-Reply-To or References headers, or else sent
 * from an address MailPilot emailed from this mailbox's address in the last {@link #ADDRESS_DAYS} days.
 * Everything else in the mailbox is never copied.
 *
 * <p>Replies belong to the campaign's owner: with {@code campaign.reply.view} on OWN, only replies to one's
 * own campaigns are seen, and any other is "not found".
 */
@Service
public class ReplyService {

    public static final String VIEW = "campaign.reply.view";
    static final int ADDRESS_DAYS = 180;

    private static final String ROW =
            """
            select r.id, r.from_email, r.from_name, r.subject, r.snippet, r.campaign_id, j.campaign_name,
                   r.contact_id, r.mailbox_id, b.name as mailbox_name, r.auto_reply,
                   jsonb_array_length(r.attachments) > 0 as has_attachments, r.received_at, r.read_at
            from reply r
            join send_job j on j.id = r.job_id
            join bounce_mailbox b on b.id = r.mailbox_id
            """;
    private static final String MINE = "(cast(:owner as uuid) is null or r.owner_id = cast(:owner as uuid))";

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public ReplyService(NamedParameterJdbcTemplate jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    // ---- reading the mailbox

    /** The email it answers, and so its send, campaign, owner and contact. */
    private record Answered(UUID messageId, UUID jobId, UUID campaignId, UUID ownerId, UUID contactId) {}

    /**
     * Keeps the email when it is a reply to one MailPilot sent. Returns whether it was kept now (false for
     * other emails and for replies already kept).
     *
     * @param mailboxAddress the mailbox's sign-in name (usually the From address replies come back to)
     * @param headersOnly the email was too large to read whole: {@code raw} holds only its headers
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
        String matchedBy = "HEADER";
        Optional<Answered> answered = byHeader(p.answers());
        if (answered.isEmpty()) {
            matchedBy = "ADDRESS";
            answered = byAddress(p.fromEmail(), box, received);
        }
        if (answered.isEmpty()) {
            return false;
        }
        Answered a = answered.get();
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
                .addValue("matchedBy", matchedBy)
                .addValue("fromEmail", p.fromEmail())
                .addValue("fromName", p.fromName())
                .addValue("subject", p.subject())
                .addValue("snippet", headersOnly ? null : p.snippet())
                .addValue("text", noNul(p.text()))
                .addValue("html", noNul(p.html()))
                .addValue("attachments", attachmentsJson(p.attachments()))
                .addValue("auto", p.autoReply())
                .addValue("tooLarge", headersOnly)
                .addValue("received", Timestamp.from(received))
                .addValue("now", Timestamp.from(Instant.now(clock)));
        return jdbc.update(
                        """
                        insert into reply (id, mailbox_id, uid, header_id, message_id, job_id, campaign_id, owner_id,
                                           contact_id, matched_by, from_email, from_name, subject, snippet, text_body,
                                           html_body, attachments, auto_reply, too_large, received_at, created_at)
                        values (:id, :mailbox, :uid, :headerId, :message, :job, :campaign, :owner, :contact,
                                :matchedBy, :fromEmail, :fromName, :subject, :snippet, :text, :html,
                                cast(:attachments as jsonb), :auto, :tooLarge, :received, :now)
                        on conflict (mailbox_id, header_id) do nothing
                        """,
                        args)
                > 0;
    }

    private Optional<Answered> byHeader(List<UUID> ids) {
        for (UUID id : ids) {
            List<Answered> found = jdbc.query(
                    """
                    select m.id, m.job_id, j.campaign_id, j.owner_id, m.contact_id
                    from send_message m join send_job j on j.id = m.job_id
                    where m.id = :id
                    """,
                    new MapSqlParameterSource("id", id),
                    ReplyService::answered);
            if (!found.isEmpty()) {
                return Optional.of(found.get(0));
            }
        }
        return Optional.empty();
    }

    /** The latest email sent to that address; from this mailbox's address when it is one. */
    private Optional<Answered> byAddress(String from, String box, Instant received) {
        List<Answered> found = jdbc.query(
                """
                select m.id, m.job_id, j.campaign_id, j.owner_id, m.contact_id
                from send_message m join send_job j on j.id = m.job_id
                where lower(m.email) = :email and m.sent_at is not null
                  and m.sent_at <= :received and m.sent_at > :since
                  and (:box = '' or lower(j.from_email) = :box)
                order by m.sent_at desc
                limit 1
                """,
                new MapSqlParameterSource()
                        .addValue("email", from)
                        .addValue("box", box.contains("@") ? box : "")
                        .addValue("received", Timestamp.from(received.plus(Duration.ofMinutes(5))))
                        .addValue("since", Timestamp.from(received.minus(Duration.ofDays(ADDRESS_DAYS)))),
                ReplyService::answered);
        return found.stream().findFirst();
    }

    private static Answered answered(ResultSet rs, int i) throws SQLException {
        return new Answered(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class),
                rs.getObject(4, UUID.class),
                rs.getObject(5, UUID.class));
    }

    // ---- the inbox

    /**
     * Replies, latest first.
     *
     * @param unread only those nobody has opened yet
     * @param automatic false: leave out out-of-office and other automatic answers
     */
    @Transactional(readOnly = true)
    public Page<ReplyRow> list(
            String q, UUID mailboxId, UUID campaignId, boolean unread, boolean automatic, int page, int size) {
        StringBuilder where = new StringBuilder(" where " + MINE);
        MapSqlParameterSource args = new MapSqlParameterSource("owner", owner().orElse(null));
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
            where.append(" and r.read_at is null");
        }
        if (!automatic) {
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

    @Transactional(readOnly = true)
    public ReplyDetail get(UUID id) {
        MapSqlParameterSource args = new MapSqlParameterSource("id", id).addValue("owner", owner().orElse(null));
        List<ReplyDetail> found = jdbc.query(
                """
                select r.id, r.from_email, r.from_name, r.subject, r.snippet, r.campaign_id, j.campaign_name,
                       r.contact_id, r.mailbox_id, b.name as mailbox_name, r.auto_reply,
                       jsonb_array_length(r.attachments) > 0 as has_attachments, r.received_at, r.read_at,
                       r.text_body, r.html_body, r.attachments, r.too_large, r.matched_by, b.username,
                       j.subject as answered_subject, m.sent_at
                from reply r
                join send_job j on j.id = r.job_id
                join bounce_mailbox b on b.id = r.mailbox_id
                join send_message m on m.id = r.message_id
                where r.id = :id and """
                        + MINE,
                args,
                (rs, i) -> new ReplyDetail(
                        row(rs, i),
                        rs.getString("text_body"),
                        rs.getString("html_body"),
                        attachments(rs.getString("attachments")),
                        rs.getBoolean("too_large"),
                        rs.getString("matched_by"),
                        rs.getString("username"),
                        rs.getString("answered_subject"),
                        instant(rs.getTimestamp("sent_at"))));
        return found.stream().findFirst().orElseThrow(() -> NotFoundException.of("Reply"));
    }

    /** Marks it read (opened) or unread again, for everyone who sees it. */
    @Transactional
    public ReplyRow markRead(UUID id, boolean read) {
        get(id);
        UUID me = MailPilotSecurity.currentUser().map(u -> u.userId()).orElse(null);
        jdbc.update(
                read
                        ? "update reply set read_at = coalesce(read_at, :now), read_by = coalesce(read_by, :me)"
                                + " where id = :id"
                        : "update reply set read_at = null, read_by = null where id = :id",
                new MapSqlParameterSource("id", id)
                        .addValue("now", Timestamp.from(Instant.now(clock)))
                        .addValue("me", me));
        return get(id).reply();
    }

    @Transactional(readOnly = true)
    public ReplySummary summary() {
        Long unread = jdbc.queryForObject(
                "select count(*) from reply r where r.read_at is null and not r.auto_reply and " + MINE,
                new MapSqlParameterSource("owner", owner().orElse(null)),
                Long.class);
        return new ReplySummary(unread == null ? 0 : unread);
    }

    @Transactional(readOnly = true)
    public Filters filters() {
        MapSqlParameterSource args = new MapSqlParameterSource("owner", owner().orElse(null));
        List<Option> mailboxes = jdbc.query(
                "select b.id, b.name, count(*) from reply r join bounce_mailbox b on b.id = r.mailbox_id where "
                        + MINE
                        + " group by b.id, b.name order by b.name",
                args,
                (rs, i) -> new Option(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)));
        List<Option> campaigns = jdbc.query(
                "select r.campaign_id, max(j.campaign_name), count(*) from reply r join send_job j on j.id = r.job_id"
                        + " where " + MINE
                        + " group by r.campaign_id order by max(r.received_at) desc limit 200",
                args,
                (rs, i) -> new Option(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)));
        return new Filters(mailboxes, campaigns);
    }

    private static Optional<UUID> owner() {
        return MailPilotSecurity.ownerLimit(VIEW);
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
                rs.getTimestamp("read_at") != null);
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
