package com.mailpilot.audience.report.application;

import com.mailpilot.common.security.MailPilotSecurity;
import java.io.IOException;
import java.io.Writer;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contact, list and group reports (T-03). Active contacts opened or clicked a campaign email in the
 * period (as delivery-service reports it, people only). The filters keep contacts of one source, or who
 * are in one list or group now. The daily total starts from the contacts there were when the period
 * began and follows the contacts added and deleted each day.
 */
@Service
public class ContactReports {

    /** What the report keeps: a source (MANUAL, IMPORT, FORM, API), a list and a group; null for all. */
    public record Filter(String source, UUID listId, UUID groupId) {}

    /**
     * @param total live contacts now
     * @param byStatus live contacts now per status
     * @param active contacts who opened or clicked in the period
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Summary(
            long total,
            Map<String, Long> byStatus,
            long added,
            long deleted,
            long unsubscribed,
            long bounced,
            long complained,
            long active,
            Double activeRate) {}

    public record Day(LocalDate date, long added, long deleted, long unsubscribed, long total) {}

    public record Source(String source, long contacts) {}

    public record ContactReport(
            LocalDate from, LocalDate to, String timeZone, Summary summary, List<Day> days, List<Source> sources) {}

    /**
     * A list or group: members now, added in the period, members who opened or clicked, and how many
     * emails they opened and links they clicked (the first time each).
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record AudienceRow(
            UUID id,
            String name,
            String status,
            long members,
            long added,
            long active,
            long opened,
            long clicked,
            Double activeRate) {}

    private static final String KEPT = "(cast(:source as varchar) is null or c.source = cast(:source as varchar))"
            + " and (cast(:list as uuid) is null or exists (select 1 from list_member lm where lm.contact_id = c.id"
            + " and lm.list_id = cast(:list as uuid)))"
            + " and (cast(:grp as uuid) is null or exists (select 1 from group_member gm where gm.contact_id = c.id"
            + " and gm.group_id = cast(:grp as uuid)))"
            + " and (cast(:owner as uuid) is null or c.created_by = cast(:owner as uuid))";

    /** Seeing reports; with the OWN scope only one's own contacts, lists and groups are counted. */
    static final String REPORT_VIEW = "analytics.report.view";

    private static final String DAY = "to_char(%s at time zone :tz, 'YYYY-MM-DD')";
    private static final String ENGAGED = "select subject_id as contact_id,"
            + " count(*) filter (where type = 'EMAIL_OPENED') as opened,"
            + " count(*) filter (where type = 'EMAIL_CLICKED') as clicked from audience_activity"
            + " where subject_type = 'CONTACT' and type in ('EMAIL_OPENED', 'EMAIL_CLICKED')"
            + " and occurred_at >= :start and occurred_at < :end group by subject_id";

    private final NamedParameterJdbcTemplate jdbc;

    public ContactReports(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The contact report, of the caller's own contacts when their report permission is OWN-scoped. */
    @Transactional(readOnly = true)
    public ContactReport contacts(ReportPeriod p, Filter f) {
        return contacts(p, f, MailPilotSecurity.ownerLimit(REPORT_VIEW).orElse(null));
    }

    /** The contact report; {@code owner}: only contacts that person created, or null for all. */
    @Transactional(readOnly = true)
    public ContactReport contacts(ReportPeriod p, Filter f, UUID owner) {
        MapSqlParameterSource a = args(p, f, owner);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        jdbc.query(
                "select c.status, count(*) from contact c where c.deleted_at is null and " + KEPT
                        + " group by c.status order by 2 desc",
                a,
                rs -> {
                    byStatus.put(rs.getString(1), rs.getLong(2));
                });
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        long added = count(
                "select count(*) from contact c where c.created_at >= :start and c.created_at < :end and " + KEPT, a);
        long deleted = count(
                "select count(*) from contact c where c.deleted_at >= :start and c.deleted_at < :end and " + KEPT, a);
        Map<String, Long> changed = new HashMap<>();
        jdbc.query(
                "select s.to_status, count(distinct s.contact_id) from contact_status_change s"
                        + " join contact c on c.id = s.contact_id where s.to_status in ('UNSUBSCRIBED', 'BOUNCED',"
                        + " 'COMPLAINED') and s.changed_at >= :start and s.changed_at < :end and " + KEPT
                        + " group by s.to_status",
                a,
                rs -> {
                    changed.put(rs.getString(1), rs.getLong(2));
                });
        long active = count(
                "select count(*) from (" + ENGAGED + ") e join contact c on c.id = e.contact_id"
                        + " where c.deleted_at is null and " + KEPT,
                a);
        Summary summary = new Summary(
                total,
                byStatus,
                added,
                deleted,
                changed.getOrDefault("UNSUBSCRIBED", 0L),
                changed.getOrDefault("BOUNCED", 0L),
                changed.getOrDefault("COMPLAINED", 0L),
                active,
                rate(active, total));
        List<Source> sources = jdbc.query(
                "select c.source, count(*) from contact c where c.created_at >= :start and c.created_at < :end and "
                        + KEPT + " group by c.source order by 2 desc",
                a,
                (rs, i) -> new Source(rs.getString(1), rs.getLong(2)));
        return new ContactReport(p.from(), p.to(), p.zone().getId(), summary, days(p, a), sources);
    }

    private List<Day> days(ReportPeriod p, MapSqlParameterSource a) {
        Map<String, long[]> by = new HashMap<>();
        jdbc.query(
                "select " + DAY.formatted("c.created_at") + ", count(*) from contact c where c.created_at >= :start"
                        + " and c.created_at < :end and " + KEPT + " group by 1",
                a,
                rs -> {
                    by.computeIfAbsent(rs.getString(1), k -> new long[3])[0] = rs.getLong(2);
                });
        jdbc.query(
                "select " + DAY.formatted("c.deleted_at") + ", count(*) from contact c where c.deleted_at >= :start"
                        + " and c.deleted_at < :end and " + KEPT + " group by 1",
                a,
                rs -> {
                    by.computeIfAbsent(rs.getString(1), k -> new long[3])[1] = rs.getLong(2);
                });
        jdbc.query(
                "select " + DAY.formatted("s.changed_at")
                        + ", count(distinct s.contact_id) from contact_status_change s"
                        + " join contact c on c.id = s.contact_id where s.to_status = 'UNSUBSCRIBED'"
                        + " and s.changed_at >= :start and s.changed_at < :end and " + KEPT + " group by 1",
                a,
                rs -> {
                    by.computeIfAbsent(rs.getString(1), k -> new long[3])[2] = rs.getLong(2);
                });
        long running = count(
                "select count(*) from contact c where c.created_at < :start"
                        + " and (c.deleted_at is null or c.deleted_at >= :start) and " + KEPT,
                a);
        List<Day> out = new java.util.ArrayList<>();
        for (LocalDate d : p.days()) {
            long[] s = by.getOrDefault(d.toString(), new long[3]);
            running += s[0] - s[1];
            out.add(new Day(d, s[0], s[1], s[2], Math.max(0, running)));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<AudienceRow> lists(ReportPeriod p) {
        return audiences(p, "contact_list", "list_member", "list_id", "null");
    }

    @Transactional(readOnly = true)
    public List<AudienceRow> groups(ReportPeriod p) {
        return audiences(p, "contact_group", "group_member", "group_id", "x.status");
    }

    private List<AudienceRow> audiences(ReportPeriod p, String table, String members, String key, String status) {
        return jdbc.query(
                "with e as (" + ENGAGED + ") select x.id, x.name, " + status + " as status,"
                        + " count(m.contact_id) filter (where c.deleted_at is null) as members,"
                        + " count(m.contact_id) filter (where c.deleted_at is null and m.added_at >= :start"
                        + " and m.added_at < :end) as added,"
                        + " count(e.contact_id) filter (where c.deleted_at is null) as active,"
                        + " coalesce(sum(e.opened) filter (where c.deleted_at is null), 0) as opened,"
                        + " coalesce(sum(e.clicked) filter (where c.deleted_at is null), 0) as clicked"
                        + " from " + table + " x left join " + members + " m on m." + key + " = x.id"
                        + " left join contact c on c.id = m.contact_id left join e on e.contact_id = m.contact_id"
                        + " where x.deleted_at is null"
                        + " and (cast(:owner as uuid) is null or x.created_by = cast(:owner as uuid))"
                        + " group by x.id order by members desc, lower(x.name)",
                args(
                        p,
                        new Filter(null, null, null),
                        MailPilotSecurity.ownerLimit(REPORT_VIEW).orElse(null)),
                (rs, i) -> new AudienceRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("status"),
                        rs.getLong("members"),
                        rs.getLong("added"),
                        rs.getLong("active"),
                        rs.getLong("opened"),
                        rs.getLong("clicked"),
                        rate(rs.getLong("active"), rs.getLong("members"))));
    }

    public void contactsCsv(ReportPeriod p, Filter f, Writer out) throws IOException {
        ContactReport r = contacts(p, f);
        Csv.row(out, "Day", "Added", "Deleted", "Unsubscribed", "Contacts at the end of the day");
        for (Day d : r.days()) {
            Csv.row(out, d.date(), d.added(), d.deleted(), d.unsubscribed(), d.total());
        }
    }

    public void audiencesCsv(List<AudienceRow> rows, String kind, Writer out) throws IOException {
        Csv.row(
                out,
                kind,
                "Members",
                "Added in the period",
                "Active members",
                "Active %",
                "Emails opened",
                "Links clicked");
        for (AudienceRow r : rows) {
            Csv.row(
                    out,
                    r.name(),
                    r.members(),
                    r.added(),
                    r.active(),
                    r.activeRate() == null ? "" : String.format(Locale.ROOT, "%.2f", r.activeRate() * 100),
                    r.opened(),
                    r.clicked());
        }
    }

    private long count(String sql, MapSqlParameterSource a) {
        Long n = jdbc.queryForObject(sql, a, Long.class);
        return n == null ? 0 : n;
    }

    private static MapSqlParameterSource args(ReportPeriod p, Filter f, UUID owner) {
        return new MapSqlParameterSource()
                .addValue("owner", owner == null ? null : owner.toString())
                .addValue("start", Timestamp.from(p.start()))
                .addValue("end", Timestamp.from(p.end()))
                .addValue("tz", p.zone().getId())
                .addValue("source", f.source())
                .addValue("list", f.listId() == null ? null : f.listId().toString())
                .addValue("grp", f.groupId() == null ? null : f.groupId().toString());
    }

    static Double rate(long part, long whole) {
        return whole <= 0 ? null : (double) part / whole;
    }
}
