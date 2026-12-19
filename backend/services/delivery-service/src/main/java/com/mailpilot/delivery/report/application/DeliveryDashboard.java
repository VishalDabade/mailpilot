package com.mailpilot.delivery.report.application;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.delivery.report.application.CampaignReports.CampaignReport;
import com.mailpilot.delivery.report.application.CampaignReports.Day;
import com.mailpilot.delivery.report.application.CampaignReports.Metrics;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dashboard's sending figures (T-04): the totals and days of the campaign report for the period, how
 * many campaigns were sent in it, and the emails sent this calendar month (in the viewer's time zone), for
 * the account usage card (emails a provider accepted).
 */
@Service
public class DeliveryDashboard {

    public record Overview(
            LocalDate from,
            LocalDate to,
            String timeZone,
            long campaignsSent,
            Metrics totals,
            List<Day> days,
            long sentThisMonth,
            LocalDate monthStart) {}

    private final CampaignReports reports;
    private final NamedParameterJdbcTemplate jdbc;

    public DeliveryDashboard(CampaignReports reports, NamedParameterJdbcTemplate jdbc) {
        this.reports = reports;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Overview overview(ReportPeriod p) {
        // with an OWN-scoped dashboard permission, only the caller's own campaigns are counted
        UUID owner = MailPilotSecurity.ownerLimit("dashboard.overview.view").orElse(null);
        CampaignReport r = reports.report(p, null, owner);
        ZonedDateTime monthStart = LocalDate.now(p.zone()).withDayOfMonth(1).atStartOfDay(p.zone());
        Long sent = jdbc.queryForObject(
                "select count(*) from send_message m join send_job j on j.id = m.job_id where m.sent_at >= :start"
                        + " and (cast(:owner as uuid) is null or j.owner_id = cast(:owner as uuid))",
                new MapSqlParameterSource("start", java.sql.Timestamp.from(monthStart.toInstant()))
                        .addValue("owner", owner == null ? null : owner.toString()),
                Long.class);
        return new Overview(
                r.from(),
                r.to(),
                r.timeZone(),
                r.campaigns().size(),
                r.totals(),
                r.days(),
                sent == null ? 0 : sent,
                monthStart.toLocalDate());
    }
}
