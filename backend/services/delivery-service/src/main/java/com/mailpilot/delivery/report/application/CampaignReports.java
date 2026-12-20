package com.mailpilot.delivery.report.application;

import com.mailpilot.common.security.MailPilotSecurity;
import java.io.IOException;
import java.io.Writer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Campaign reports (T-03): every campaign sent in a period with its numbers, the totals, and what happened
 * each day. A campaign's numbers count everything that happened to it so far (opens a week later too);
 * the days count what happened on each day, whichever campaign it belonged to.
 *
 * <p>Sent: emails tried (accepted, bounced or refused). Delivered: accepted and not bounced later.
 * Opens and clicks are by people (machines are left out, T-02); unique: people, not times. Rates are
 * shares of delivered, except delivery and bounce rates (of sent) and click-to-open (of unique opens).
 */
@Service
public class CampaignReports {

    /** Numbers of one campaign, or of all; a rate is null when there is nothing to divide by. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Metrics(
            long recipients,
            long sent,
            long delivered,
            long bounced,
            long complained,
            long unsubscribed,
            long uniqueOpens,
            long opens,
            long uniqueClicks,
            long clicks,
            Double deliveryRate,
            Double bounceRate,
            Double openRate,
            Double clickRate,
            Double clickToOpenRate,
            Double unsubscribeRate,
            Double complaintRate,
            long replied,
            Double replyRate) {

        @SuppressWarnings("checkstyle:ParameterNumber")
        static Metrics of(
                long recipients,
                long sent,
                long delivered,
                long bounced,
                long complained,
                long unsubscribed,
                long uniqueOpens,
                long opens,
                long uniqueClicks,
                long clicks,
                long replied) {
            return new Metrics(
                    recipients,
                    sent,
                    delivered,
                    bounced,
                    complained,
                    unsubscribed,
                    uniqueOpens,
                    opens,
                    uniqueClicks,
                    clicks,
                    rate(delivered, sent),
                    rate(bounced, sent),
                    rate(uniqueOpens, delivered),
                    rate(uniqueClicks, delivered),
                    rate(uniqueClicks, uniqueOpens),
                    rate(unsubscribed, delivered),
                    rate(complained, delivered),
                    replied,
                    rate(replied, delivered));
        }
    }

    /** One campaign's send. {@code status} as the send's: SENDING, SENT, FAILED, CANCELLED, ... */
    public record CampaignRow(
            UUID campaignId,
            String name,
            Instant sentAt,
            String status,
            boolean trackOpens,
            boolean trackClicks,
            Metrics metrics) {}

    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Day(
            LocalDate date,
            long sent,
            long opens,
            long uniqueOpens,
            long clicks,
            long uniqueClicks,
            long bounces,
            long unsubscribes) {}

    /** A campaign sent in the period, to filter by. */
    public record Option(UUID campaignId, String name) {}

    public record CampaignReport(
            LocalDate from,
            LocalDate to,
            String timeZone,
            Metrics totals,
            List<Day> days,
            List<CampaignRow> campaigns,
            List<Option> options) {}

    private static final String IN_PERIOD =
            "coalesce(j.started_at, j.created_at) >= :start" + " and coalesce(j.started_at, j.created_at) < :end";
    /** The chosen campaign (all for null) and, with an OWN-scoped report permission, the caller's own only. */
    private static final String CHOSEN = "(cast(:campaign as uuid) is null or j.campaign_id = cast(:campaign as uuid))"
            + " and (cast(:owner as uuid) is null or j.owner_id = cast(:owner as uuid))";

    static final String REPORT_VIEW = "analytics.report.view";

    private final NamedParameterJdbcTemplate jdbc;

    public CampaignReports(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The report, of the caller's own campaigns when their report permission is OWN-scoped. */
    @Transactional(readOnly = true)
    public CampaignReport report(ReportPeriod p, UUID campaignId) {
        return report(p, campaignId, MailPilotSecurity.ownerLimit(REPORT_VIEW).orElse(null));
    }

    /** The report; {@code owner}: only campaigns that person owns, or null for all. */
    @Transactional(readOnly = true)
    public CampaignReport report(ReportPeriod p, UUID campaignId, UUID owner) {
        MapSqlParameterSource args = args(p, campaignId, owner);
        List<CampaignRow> rows = jdbc.query(
                "select j.campaign_id, j.campaign_name, coalesce(j.started_at, j.created_at) as at, j.status,"
                        + " j.track_opens, j.track_clicks,"
                        + " coalesce(j.recipients_total, j.recipients_received) as recipients,"
                        + " count(m.id) filter (where m.status in ('SENT', 'COMPLAINED', 'BOUNCED', 'FAILED')) as sent,"
                        + " count(m.id) filter (where m.sent_at is not null and m.status <> 'BOUNCED') as delivered,"
                        + " count(m.id) filter (where m.status = 'BOUNCED') as bounced,"
                        + " count(m.id) filter (where m.status = 'COMPLAINED') as complained,"
                        + " (select count(*) from campaign_unsubscribe u where u.campaign_id = j.campaign_id) as unsub,"
                        + " count(m.opened_at) as uopens, coalesce(sum(m.opens), 0) as opens,"
                        + " count(m.clicked_at) as uclicks, coalesce(sum(m.clicks), 0) as clicks,"
                        // people who wrote back; out-of-office and other automatic answers left out
                        + " (select count(distinct r.contact_id) from reply r where r.job_id = j.id"
                        + " and not r.auto_reply) as replied"
                        + " from send_job j left join send_message m on m.job_id = j.id"
                        + " where " + IN_PERIOD + " and " + CHOSEN
                        + " group by j.id order by at desc",
                args,
                (rs, i) -> new CampaignRow(
                        rs.getObject("campaign_id", UUID.class),
                        rs.getString("campaign_name"),
                        instant(rs, "at"),
                        rs.getString("status"),
                        rs.getBoolean("track_opens"),
                        rs.getBoolean("track_clicks"),
                        Metrics.of(
                                rs.getLong("recipients"),
                                rs.getLong("sent"),
                                rs.getLong("delivered"),
                                rs.getLong("bounced"),
                                rs.getLong("complained"),
                                rs.getLong("unsub"),
                                rs.getLong("uopens"),
                                rs.getLong("opens"),
                                rs.getLong("uclicks"),
                                rs.getLong("clicks"),
                                rs.getLong("replied"))));
        List<Option> options = jdbc.query(
                "select j.campaign_id, j.campaign_name from send_job j where " + IN_PERIOD
                        + " and (cast(:owner as uuid) is null or j.owner_id = cast(:owner as uuid))"
                        + " order by coalesce(j.started_at, j.created_at) desc",
                args,
                (rs, i) -> new Option(rs.getObject("campaign_id", UUID.class), rs.getString("campaign_name")));
        return new CampaignReport(p.from(), p.to(), p.zone().getId(), totals(rows), days(p, args), rows, options);
    }

    /** The campaigns of the report as CSV, one row each, with a total row. */
    public void csv(ReportPeriod p, UUID campaignId, Writer out) throws IOException {
        CampaignReport r = report(p, campaignId);
        Csv.row(
                out,
                "Campaign",
                "Sent on",
                "Recipients",
                "Sent",
                "Delivered",
                "Delivery rate %",
                "Unique opens",
                "Opens",
                "Open rate %",
                "Unique clicks",
                "Clicks",
                "Click rate %",
                "Click-to-open rate %",
                "Bounces",
                "Bounce rate %",
                "Unsubscribes",
                "Spam complaints",
                "Replied",
                "Reply rate %");
        for (CampaignRow c : r.campaigns()) {
            row(
                    out,
                    c.name(),
                    c.sentAt() == null
                            ? ""
                            : c.sentAt().atZone(p.zone()).toLocalDate().toString(),
                    c.metrics());
        }
        row(out, "Total", "", r.totals());
    }

    private static void row(Writer out, String name, String on, Metrics m) throws IOException {
        Csv.row(
                out,
                name,
                on,
                m.recipients(),
                m.sent(),
                m.delivered(),
                pct(m.deliveryRate()),
                m.uniqueOpens(),
                m.opens(),
                pct(m.openRate()),
                m.uniqueClicks(),
                m.clicks(),
                pct(m.clickRate()),
                pct(m.clickToOpenRate()),
                m.bounced(),
                pct(m.bounceRate()),
                m.unsubscribed(),
                m.complained(),
                m.replied(),
                pct(m.replyRate()));
    }

    private static String pct(Double rate) {
        return rate == null ? "" : String.format(java.util.Locale.ROOT, "%.2f", rate * 100);
    }

    private static Metrics totals(List<CampaignRow> rows) {
        long[] t = new long[11];
        for (CampaignRow r : rows) {
            Metrics m = r.metrics();
            long[] v = {
                m.recipients(),
                m.sent(),
                m.delivered(),
                m.bounced(),
                m.complained(),
                m.unsubscribed(),
                m.uniqueOpens(),
                m.opens(),
                m.uniqueClicks(),
                m.clicks(),
                m.replied()
            };
            for (int i = 0; i < t.length; i++) {
                t[i] += v[i];
            }
        }
        return Metrics.of(t[0], t[1], t[2], t[3], t[4], t[5], t[6], t[7], t[8], t[9], t[10]);
    }

    private List<Day> days(ReportPeriod p, MapSqlParameterSource args) {
        String day = "to_char(%s at time zone :tz, 'YYYY-MM-DD')";
        String jobs = "((cast(:campaign as uuid) is null and cast(:owner as uuid) is null)"
                + " or %s in (select j.id from send_job j where " + CHOSEN + "))";
        Map<String, long[]> by = new HashMap<>();
        jdbc.query(
                "select " + day.formatted("m.sent_at") + " as d, count(*) from send_message m"
                        + " where m.sent_at >= :start and m.sent_at < :end and " + jobs.formatted("m.job_id")
                        + " group by 1",
                args,
                rs -> {
                    slot(by, rs)[0] = rs.getLong(2);
                });
        jdbc.query(
                "select " + day.formatted("e.occurred_at") + " as d, e.kind, count(*), count(distinct e.message_id)"
                        + " from track_event e where not e.machine and e.occurred_at >= :start"
                        + " and e.occurred_at < :end and " + jobs.formatted("e.job_id") + " group by 1, 2",
                args,
                rs -> {
                    long[] s = slot(by, rs);
                    int at = "OPEN".equals(rs.getString(2)) ? 1 : 3;
                    s[at] = rs.getLong(3);
                    s[at + 1] = rs.getLong(4);
                });
        jdbc.query(
                "select " + day.formatted("b.occurred_at") + " as d, count(*) from bounce_event b"
                        + " where b.kind in ('HARD', 'SOFT', 'BLOCKED') and b.occurred_at >= :start"
                        + " and b.occurred_at < :end and (cast(:campaign as uuid) is null"
                        + " or b.campaign_id = cast(:campaign as uuid)) group by 1",
                args,
                rs -> {
                    slot(by, rs)[5] = rs.getLong(2);
                });
        jdbc.query(
                "select " + day.formatted("u.occurred_at") + " as d, count(*) from campaign_unsubscribe u"
                        + " where u.occurred_at >= :start and u.occurred_at < :end and (cast(:campaign as uuid) is null"
                        + " or u.campaign_id = cast(:campaign as uuid)) group by 1",
                args,
                rs -> {
                    slot(by, rs)[6] = rs.getLong(2);
                });
        return p.days().stream()
                .map(d -> {
                    long[] s = by.getOrDefault(d.toString(), new long[7]);
                    return new Day(d, s[0], s[1], s[2], s[3], s[4], s[5], s[6]);
                })
                .toList();
    }

    private static long[] slot(Map<String, long[]> by, ResultSet rs) throws SQLException {
        return by.computeIfAbsent(rs.getString(1), k -> new long[7]);
    }

    private static MapSqlParameterSource args(ReportPeriod p, UUID campaignId, UUID owner) {
        return new MapSqlParameterSource()
                .addValue("owner", owner == null ? null : owner.toString())
                .addValue("start", Timestamp.from(p.start()))
                .addValue("end", Timestamp.from(p.end()))
                .addValue("tz", p.zone().getId())
                .addValue("campaign", campaignId == null ? null : campaignId.toString());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    static Double rate(long part, long whole) {
        return whole <= 0 ? null : (double) part / whole;
    }
}
