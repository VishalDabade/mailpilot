package com.mailpilot.delivery.report.application;

import com.mailpilot.delivery.report.application.CampaignReports.CampaignReport;
import com.mailpilot.delivery.report.application.CampaignReports.Day;
import com.mailpilot.delivery.report.application.CampaignReports.Metrics;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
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
        CampaignReport r = reports.report(p, null);
        ZonedDateTime monthStart = LocalDate.now(p.zone()).withDayOfMonth(1).atStartOfDay(p.zone());
        Long sent = jdbc.queryForObject(
                "select count(*) from send_message m where m.sent_at >= :start",
                new MapSqlParameterSource("start", java.sql.Timestamp.from(monthStart.toInstant())),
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
