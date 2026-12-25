package com.mailpilot.delivery.reply.application;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyRow;
import com.mailpilot.delivery.sending.application.ContactFields;
import com.mailpilot.delivery.sending.application.ContactFields.SentCopy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Sent folder of the Replies page: the campaign emails each contact was sent and the answers sent from
 * MailPilot, newest first, beside the replies they got. Read only.
 *
 * <p>Seen like replies: with {@code campaign.reply.view} on OWN, only one's own campaigns' emails and the
 * answers to their replies; any other is "not found".
 */
@Service
public class SentMail {

    /** A campaign email to one contact, or an answer sent from MailPilot to a reply. */
    public enum Kind {
        CAMPAIGN,
        ANSWER
    }

    /**
     * One sent email in the list.
     *
     * @param id the campaign email ({@code send_message}) or the answer ({@code reply_answer})
     * @param replyId for an answer: the reply it answers
     * @param replies for a campaign email: the replies from people it got
     */
    public record SentRow(
            Kind kind,
            UUID id,
            UUID replyId,
            UUID campaignId,
            String campaignName,
            UUID contactId,
            String fromEmail,
            String toEmail,
            String subject,
            String status,
            Instant sentAt,
            Instant openedAt,
            Instant clickedAt,
            long replies) {}

    /** One campaign email as its contact got it, with the replies it got: a conversation. */
    public record SentDetail(
            UUID id,
            UUID campaignId,
            String campaignName,
            UUID contactId,
            String fromEmail,
            String fromName,
            String toEmail,
            String subject,
            String status,
            Instant sentAt,
            Instant openedAt,
            Instant clickedAt,
            String html,
            List<ReplyRow> replies) {}

    private static final String CAMPAIGN_OWNER = "(cast(:owner as uuid) is null or j.owner_id = cast(:owner as uuid))";
    private static final String REPLY_OWNER = "(cast(:owner as uuid) is null or r.owner_id = cast(:owner as uuid))";

    private final NamedParameterJdbcTemplate jdbc;
    private final ContactFields contacts;
    private final ReplyService replies;

    public SentMail(NamedParameterJdbcTemplate jdbc, ContactFields contacts, ReplyService replies) {
        this.jdbc = jdbc;
        this.contacts = contacts;
        this.replies = replies;
    }

    /**
     * Sent emails, newest first.
     *
     * @param mailboxId only those sent from this mailbox's address (campaign emails) or answering its replies
     * @param contactId only those to this contact
     */
    @Transactional(readOnly = true)
    public Page<SentRow> list(String q, UUID mailboxId, UUID contactId, int page, int size) {
        MapSqlParameterSource args = new MapSqlParameterSource("owner", owner());
        StringBuilder campaign = new StringBuilder(" where m.sent_at is not null and " + CAMPAIGN_OWNER);
        StringBuilder answer = new StringBuilder(" where " + REPLY_OWNER);
        if (mailboxId != null) {
            campaign.append(" and lower(j.from_email) = (select lower(b.username) from bounce_mailbox b"
                    + " where b.id = :mailbox)");
            answer.append(" and r.mailbox_id = :mailbox");
            args.addValue("mailbox", mailboxId);
        }
        if (contactId != null) {
            campaign.append(" and m.contact_id = :contact");
            answer.append(" and r.contact_id = :contact");
            args.addValue("contact", contactId);
        }
        if (q != null && !q.isBlank()) {
            String like = "%"
                    + q.trim()
                            .toLowerCase(Locale.ROOT)
                            .replace("\\", "\\\\")
                            .replace("%", "\\%")
                            .replace("_", "\\_")
                    + "%";
            campaign.append(
                    " and (lower(m.email) like :q or lower(j.subject) like :q" + " or lower(j.campaign_name) like :q)");
            answer.append(" and (lower(a.to_email) like :q or lower(a.subject) like :q"
                    + " or lower(j.campaign_name) like :q)");
            args.addValue("q", like);
        }
        String campaigns =
                """
                select 'CAMPAIGN' as kind, m.id, cast(null as uuid) as reply_id, j.campaign_id, j.campaign_name,
                       m.contact_id, j.from_email, m.email as to_email, j.subject, cast(m.data as text) as data,
                       m.status, m.sent_at, m.opened_at, m.clicked_at,
                       (select count(*) from reply x where x.message_id = m.id and not x.auto_reply) as replies
                from send_message m
                join send_job j on j.id = m.job_id
                """
                        + campaign;
        String answers =
                """
                select 'ANSWER' as kind, a.id, a.reply_id, r.campaign_id, j.campaign_name, r.contact_id,
                       a.from_email, a.to_email, a.subject, cast(null as text) as data, a.status, a.sent_at,
                       cast(null as timestamptz) as opened_at, cast(null as timestamptz) as clicked_at,
                       cast(0 as bigint) as replies
                from reply_answer a
                join reply r on r.id = a.reply_id
                join send_job j on j.id = r.job_id
                """
                        + answer;
        String all = "(" + campaigns + " union all " + answers + ") s";
        Long total = jdbc.queryForObject("select count(*) from " + all, args, Long.class);
        args.addValue("limit", size).addValue("offset", (long) page * size);
        List<SentRow> rows = jdbc.query(
                "select * from " + all + " order by s.sent_at desc, s.id desc limit :limit offset :offset",
                args,
                this::row);
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    /** One campaign email as its contact got it, with its replies. */
    @Transactional(readOnly = true)
    public SentDetail get(UUID messageId) {
        List<SentDetail> found = jdbc.query(
                """
                select m.id, j.campaign_id, j.campaign_name, m.contact_id, j.from_email, j.from_name, m.email,
                       m.status, m.sent_at, m.opened_at, m.clicked_at
                from send_message m
                join send_job j on j.id = m.job_id
                where m.id = :id and m.sent_at is not null and """
                        + CAMPAIGN_OWNER,
                new MapSqlParameterSource("owner", owner()).addValue("id", messageId),
                (rs, i) -> {
                    SentCopy copy = contacts.copy(messageId);
                    return new SentDetail(
                            rs.getObject("id", UUID.class),
                            rs.getObject("campaign_id", UUID.class),
                            rs.getString("campaign_name"),
                            rs.getObject("contact_id", UUID.class),
                            rs.getString("from_email"),
                            rs.getString("from_name"),
                            rs.getString("email"),
                            copy.subject(),
                            rs.getString("status"),
                            instant(rs.getTimestamp("sent_at")),
                            instant(rs.getTimestamp("opened_at")),
                            instant(rs.getTimestamp("clicked_at")),
                            copy.html(),
                            replies.toMessage(messageId));
                });
        return found.stream().findFirst().orElseThrow(() -> NotFoundException.of("Email"));
    }

    /** The campaign email a reply answers, as its contact got it: the start of the conversation. */
    @Transactional(readOnly = true)
    public SentDetail original(UUID replyId) {
        return get(replies.answeredMessage(replyId));
    }

    private SentRow row(ResultSet rs, int i) throws SQLException {
        String data = rs.getString("data");
        String subject = rs.getString("subject");
        return new SentRow(
                Kind.valueOf(rs.getString("kind")),
                rs.getObject("id", UUID.class),
                rs.getObject("reply_id", UUID.class),
                rs.getObject("campaign_id", UUID.class),
                rs.getString("campaign_name"),
                rs.getObject("contact_id", UUID.class),
                rs.getString("from_email"),
                rs.getString("to_email"),
                data == null ? subject : contacts.text(subject, data),
                rs.getString("status"),
                instant(rs.getTimestamp("sent_at")),
                instant(rs.getTimestamp("opened_at")),
                instant(rs.getTimestamp("clicked_at")),
                rs.getLong("replies"));
    }

    private static UUID owner() {
        return MailPilotSecurity.ownerLimit(ReplyService.VIEW).orElse(null);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
