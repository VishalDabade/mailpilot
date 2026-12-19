package com.mailpilot.delivery.report.application;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import java.io.IOException;
import java.io.Writer;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each recipient of a campaign (T-03): whether the email went out, bounced, was opened and clicked (by
 * people; machines left out), which links they clicked and how often, and whether they unsubscribed or
 * marked it as spam. Covers every send of the campaign.
 */
@Service
public class RecipientReports {

    /** Who to keep: everyone, or those who opened, clicked, did not open, bounced, unsubscribed, complained. */
    public enum Show {
        ALL,
        OPENED,
        CLICKED,
        NOT_OPENED,
        BOUNCED,
        UNSUBSCRIBED,
        COMPLAINED
    }

    /** A link the person clicked: clicks by them, and the first and last time. */
    public record LinkClick(String url, long clicks, Instant firstAt, Instant lastAt) {}

    /**
     * @param status QUEUED, SENDING, SENT, DEFERRED, FAILED, BOUNCED, COMPLAINED or CANCELLED
     * @param bounce HARD, SOFT or BLOCKED when a bounce came back for this email; else null
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record RecipientRow(
            UUID messageId,
            UUID contactId,
            String email,
            String status,
            Instant sentAt,
            String bounce,
            Instant openedAt,
            int opens,
            Instant clickedAt,
            int clicks,
            Instant unsubscribedAt,
            List<LinkClick> links) {}

    /** The campaign's links (to filter by), with how many people clicked each. */
    public record LinkOption(String url, long people, long clicks) {}

    public record Overview(UUID campaignId, String name, long recipients, List<LinkOption> links) {}

    private static final String FROM = " from send_message m join send_job j on j.id = m.job_id"
            + " left join campaign_unsubscribe u on u.campaign_id = j.campaign_id and u.contact_id = m.contact_id"
            + " left join lateral (select b.kind from bounce_event b where b.message_id = m.id"
            + " and b.kind in ('HARD', 'SOFT', 'BLOCKED') order by b.occurred_at desc limit 1) b on true"
            + " where j.campaign_id = :campaign"
            + " and (cast(:q as varchar) is null or lower(m.email) like cast(:q as varchar) escape '\\')"
            + " and (cast(:link as varchar) is null or exists (select 1 from track_event te"
            + " join track_link tl on tl.job_id = te.job_id and tl.idx = te.link_idx where te.message_id = m.id"
            + " and te.kind = 'CLICK' and not te.machine and tl.url = cast(:link as varchar)))";
    private static final String DELIVERED = "m.sent_at is not null and m.status <> 'BOUNCED' and b.kind is null";

    private final NamedParameterJdbcTemplate jdbc;

    public RecipientReports(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Overview overview(UUID campaignId) {
        requireReach(campaignId);
        MapSqlParameterSource a = new MapSqlParameterSource("campaign", campaignId);
        List<String> names = jdbc.queryForList(
                "select campaign_name from send_job where campaign_id = :campaign"
                        + " order by coalesce(started_at, created_at) desc limit 1",
                a,
                String.class);
        if (names.isEmpty()) {
            throw new NotFoundException("CAMPAIGN_NOT_SENT", "This campaign has not been sent.");
        }
        Long recipients = jdbc.queryForObject(
                "select count(*) from send_message m join send_job j on j.id = m.job_id"
                        + " where j.campaign_id = :campaign",
                a,
                Long.class);
        List<LinkOption> links = jdbc.query(
                "select tl.url, count(distinct te.message_id) as people, count(te.id) as clicks from track_link tl"
                        + " join send_job j on j.id = tl.job_id left join track_event te on te.job_id = tl.job_id"
                        + " and te.link_idx = tl.idx and te.kind = 'CLICK' and not te.machine"
                        + " where j.campaign_id = :campaign group by tl.url order by people desc, min(tl.idx)",
                a,
                (rs, i) -> new LinkOption(rs.getString("url"), rs.getLong("people"), rs.getLong("clicks")));
        return new Overview(campaignId, names.get(0), recipients == null ? 0 : recipients, links);
    }

    @Transactional(readOnly = true)
    public Page<RecipientRow> recipients(UUID campaignId, Show show, String q, String link, int page, int size) {
        requireReach(campaignId);
        MapSqlParameterSource a = args(campaignId, q, link);
        String where = FROM + condition(show);
        Long total = jdbc.queryForObject("select count(*)" + where, a, Long.class);
        a.addValue("limit", size).addValue("offset", (long) page * size);
        List<RecipientRow> rows = rows(where + " order by lower(m.email), m.id limit :limit offset :offset", a);
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    /** One line per recipient and link clicked (a recipient with no clicks gets one line with no link). */
    public void csv(UUID campaignId, Show show, String q, String link, ZoneId zone, Writer out) throws IOException {
        requireReach(campaignId);
        DateTimeFormatter time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
        Csv.row(
                out,
                "Email",
                "Status",
                "Sent",
                "Bounce",
                "First opened",
                "Opens",
                "First clicked",
                "Clicks",
                "Unsubscribed",
                "Link",
                "Link clicks",
                "Link first clicked");
        MapSqlParameterSource a = args(campaignId, q, link);
        String where = FROM + condition(show) + " order by lower(m.email), m.id limit :limit offset :offset";
        int batch = 1000;
        for (int offset = 0; ; offset += batch) {
            a.addValue("limit", batch).addValue("offset", offset);
            List<RecipientRow> rows = rows(where, a);
            for (RecipientRow r : rows) {
                Object[] base = {
                    r.email(),
                    r.status(),
                    at(time, r.sentAt()),
                    r.bounce(),
                    at(time, r.openedAt()),
                    r.opens(),
                    at(time, r.clickedAt()),
                    r.clicks(),
                    at(time, r.unsubscribedAt())
                };
                if (r.links().isEmpty()) {
                    Csv.row(out, concat(base, "", "", ""));
                }
                for (LinkClick l : r.links()) {
                    Csv.row(out, concat(base, l.url(), l.clicks(), at(time, l.firstAt())));
                }
            }
            if (rows.size() < batch) {
                return;
            }
        }
    }

    private List<RecipientRow> rows(String where, MapSqlParameterSource a) {
        List<RecipientRow> rows = jdbc.query(
                "select m.id, m.contact_id, m.email, m.status, m.sent_at, b.kind as bounce, m.opened_at, m.opens,"
                        + " m.clicked_at, m.clicks, u.occurred_at as unsubscribed_at" + where,
                a,
                (rs, i) -> new RecipientRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("contact_id", UUID.class),
                        rs.getString("email"),
                        rs.getString("status"),
                        instant(rs.getTimestamp("sent_at")),
                        rs.getString("bounce"),
                        instant(rs.getTimestamp("opened_at")),
                        rs.getInt("opens"),
                        instant(rs.getTimestamp("clicked_at")),
                        rs.getInt("clicks"),
                        instant(rs.getTimestamp("unsubscribed_at")),
                        new ArrayList<>()));
        if (rows.isEmpty()) {
            return rows;
        }
        Map<UUID, RecipientRow> byId = new HashMap<>();
        rows.forEach(r -> byId.put(r.messageId(), r));
        jdbc.query(
                "select te.message_id, tl.url, count(*) as clicks, min(te.occurred_at) as first_at,"
                        + " max(te.occurred_at) as last_at from track_event te join track_link tl"
                        + " on tl.job_id = te.job_id and tl.idx = te.link_idx where te.kind = 'CLICK'"
                        + " and not te.machine and te.message_id in (:ids) group by te.message_id, tl.url"
                        + " order by clicks desc, first_at",
                new MapSqlParameterSource("ids", byId.keySet()),
                rs -> {
                    byId.get(rs.getObject("message_id", UUID.class))
                            .links()
                            .add(new LinkClick(
                                    rs.getString("url"),
                                    rs.getLong("clicks"),
                                    instant(rs.getTimestamp("first_at")),
                                    instant(rs.getTimestamp("last_at"))));
                });
        return rows;
    }

    private static String condition(Show show) {
        return switch (show) {
            case OPENED -> " and m.opened_at is not null";
            case CLICKED -> " and m.clicked_at is not null";
            case NOT_OPENED -> " and " + DELIVERED + " and m.opened_at is null";
            case BOUNCED -> " and (m.status = 'BOUNCED' or b.kind is not null)";
            case UNSUBSCRIBED -> " and u.contact_id is not null";
            case COMPLAINED -> " and m.status = 'COMPLAINED'";
            case ALL -> "";
        };
    }

    private static MapSqlParameterSource args(UUID campaignId, String q, String link) {
        String like = q == null || q.isBlank()
                ? null
                : "%"
                        + q.trim()
                                .toLowerCase(Locale.ROOT)
                                .replace("\\", "\\\\")
                                .replace("%", "\\%")
                                .replace("_", "\\_")
                        + "%";
        return new MapSqlParameterSource()
                .addValue("campaign", campaignId)
                .addValue("q", like)
                .addValue("link", link == null || link.isBlank() ? null : link);
    }

    private static Object[] concat(Object[] base, Object... more) {
        Object[] all = new Object[base.length + more.length];
        System.arraycopy(base, 0, all, 0, base.length);
        System.arraycopy(more, 0, all, base.length, more.length);
        return all;
    }

    private static String at(DateTimeFormatter f, Instant i) {
        return i == null ? "" : f.format(i);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    /**
     * With an OWN-scoped report permission only the caller's own campaigns are reported; another person's is
     * "not found", so its existence is never revealed.
     */
    private void requireReach(UUID campaignId) {
        MailPilotSecurity.ownerLimit(CampaignReports.REPORT_VIEW).ifPresent(me -> {
            Boolean mine = jdbc.queryForObject(
                    "select exists (select 1 from send_job where campaign_id = :campaign and owner_id = :owner)",
                    new MapSqlParameterSource("campaign", campaignId).addValue("owner", me),
                    Boolean.class);
            if (!Boolean.TRUE.equals(mine)) {
                throw NotFoundException.of("Campaign");
            }
        });
    }
}
