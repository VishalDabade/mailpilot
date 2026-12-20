package com.mailpilot.delivery.reply.application;

import com.mailpilot.delivery.reply.application.ReplyViews.Candidate;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Finds the campaign email a reply answers. In order: the email its In-Reply-To or References name (HEADER);
 * else, among the emails sent to its address from this mailbox in the last {@link #ADDRESS_DAYS} days, the
 * latest whose subject it answers ("Re: Spring sale" answers "Spring sale"; merge tags match anything)
 * (SUBJECT); else the latest of them (ADDRESS). People can then move it to another email sent to the same
 * address (MANUAL).
 */
@Component
class ReplyMatcher {

    static final int ADDRESS_DAYS = 180;
    private static final int RECENT = 50;

    /** "Re:", "Fwd:" and their usual translations, with "[EXTERNAL]"-style tags, before the subject. */
    private static final Pattern PREFIX = Pattern.compile(
            "^\\s*(?:(?:re|aw|antw|sv|vs|ref|rif|fw|fwd|wg|tr|r)\\s*(?:\\[\\d+])?\\s*[:：]|\\[[^\\]]{1,30}])\\s*",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern MERGE_TAG = Pattern.compile("\\{\\{[^}]*}}|\\{[a-zA-Z_.]+}");

    /** The email a reply answers, and so its send, campaign, owner and contact. */
    record Answered(UUID messageId, UUID jobId, UUID campaignId, UUID ownerId, UUID contactId, String campaignName) {}

    record Match(Answered answered, String by) {}

    private static final String SELECT =
            """
            select m.id, m.job_id, j.campaign_id, j.owner_id, m.contact_id, j.campaign_name, j.subject, m.sent_at
            from send_message m join send_job j on j.id = m.job_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    ReplyMatcher(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param box the mailbox's address, lower case ("" when its sign-in name is not an address)
     */
    Optional<Match> match(List<UUID> named, String fromEmail, String subject, String box, Instant received) {
        for (UUID id : named) {
            List<Answered> found =
                    jdbc.query(SELECT + " where m.id = :id", new MapSqlParameterSource("id", id), ReplyMatcher::row);
            if (!found.isEmpty()) {
                return Optional.of(new Match(found.get(0), "HEADER"));
            }
        }
        record Sent(Answered answered, String subject) {}
        List<Sent> recent = jdbc.query(
                SELECT
                        + """
                        where lower(m.email) = :email and m.sent_at is not null
                          and m.sent_at <= :received and m.sent_at > :since
                          and (:box = '' or lower(j.from_email) = :box)
                        order by m.sent_at desc
                        limit :limit
                        """,
                new MapSqlParameterSource()
                        .addValue("email", fromEmail)
                        .addValue("box", box.contains("@") ? box : "")
                        .addValue("received", Timestamp.from(received.plus(Duration.ofMinutes(5))))
                        .addValue("since", Timestamp.from(received.minus(Duration.ofDays(ADDRESS_DAYS))))
                        .addValue("limit", RECENT),
                (rs, i) -> new Sent(row(rs, i), rs.getString("subject")));
        if (recent.isEmpty()) {
            return Optional.empty();
        }
        for (Sent s : recent) {
            if (answers(subject, s.subject())) {
                return Optional.of(new Match(s.answered(), "SUBJECT"));
            }
        }
        return Optional.of(new Match(recent.get(0).answered(), "ADDRESS"));
    }

    /** Whether a reply with this subject answers an email with that one. */
    static boolean answers(String replySubject, String sentSubject) {
        String reply = bare(replySubject);
        String sent = bare(sentSubject);
        if (reply.isEmpty() || sent.isEmpty()) {
            return false;
        }
        StringBuilder regex = new StringBuilder();
        Matcher m = MERGE_TAG.matcher(sent);
        int at = 0;
        while (m.find()) {
            regex.append(Pattern.quote(sent.substring(at, m.start()))).append(".*?");
            at = m.end();
        }
        regex.append(Pattern.quote(sent.substring(at)));
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL)
                .matcher(reply)
                .matches();
    }

    /** The subject without "Re:"-style prefixes, spaces squeezed, lower case. */
    static String bare(String subject) {
        String s = subject == null ? "" : subject.replaceAll("\\s+", " ").trim();
        String before;
        do {
            before = s;
            s = PREFIX.matcher(s).replaceFirst("").trim();
        } while (!s.equals(before));
        return s.toLowerCase(Locale.ROOT);
    }

    // ---- moving a reply

    /**
     * Campaign emails sent to that address, latest first: those of the owner only when {@code owner} is
     * given.
     */
    List<Candidate> candidates(String email, UUID owner, UUID current) {
        return jdbc.query(
                SELECT
                        + """
                        where lower(m.email) = :email and m.sent_at is not null
                          and (cast(:owner as uuid) is null or j.owner_id = cast(:owner as uuid))
                        order by m.sent_at desc
                        limit :limit
                        """,
                new MapSqlParameterSource()
                        .addValue("email", email.toLowerCase(Locale.ROOT))
                        .addValue("owner", owner)
                        .addValue("limit", RECENT),
                (rs, i) -> new Candidate(
                        rs.getObject("id", UUID.class),
                        rs.getObject("campaign_id", UUID.class),
                        rs.getString("campaign_name"),
                        rs.getString("subject"),
                        rs.getTimestamp("sent_at").toInstant(),
                        rs.getObject("id", UUID.class).equals(current)));
    }

    /** That email, when it was sent to the address (and belongs to the owner when one is given). */
    Optional<Answered> sentTo(UUID messageId, String email, UUID owner) {
        return jdbc
                .query(
                        SELECT
                                + """
                                where m.id = :id and lower(m.email) = :email and m.sent_at is not null
                                  and (cast(:owner as uuid) is null or j.owner_id = cast(:owner as uuid))
                                """,
                        new MapSqlParameterSource()
                                .addValue("id", messageId)
                                .addValue("email", email.toLowerCase(Locale.ROOT))
                                .addValue("owner", owner),
                        ReplyMatcher::row)
                .stream()
                .findFirst();
    }

    private static Answered row(ResultSet rs, int i) throws SQLException {
        return new Answered(
                rs.getObject("id", UUID.class),
                rs.getObject("job_id", UUID.class),
                rs.getObject("campaign_id", UUID.class),
                rs.getObject("owner_id", UUID.class),
                rs.getObject("contact_id", UUID.class),
                rs.getString("campaign_name"));
    }
}
