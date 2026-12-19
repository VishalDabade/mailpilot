package com.mailpilot.delivery.report.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.delivery.report.application.CampaignReports;
import com.mailpilot.delivery.report.application.CampaignReports.CampaignReport;
import com.mailpilot.delivery.report.application.RecipientReports;
import com.mailpilot.delivery.report.application.RecipientReports.Overview;
import com.mailpilot.delivery.report.application.RecipientReports.RecipientRow;
import com.mailpilot.delivery.report.application.RecipientReports.Show;
import com.mailpilot.delivery.report.application.ReportPeriod;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Campaign reports (T-03). */
@RestController
@RequestMapping("/api/v1/delivery/reports/campaigns")
@Tag(name = "Reports", description = "Campaign reports: sent, delivered, opens, clicks, bounces, unsubscribes")
public class CampaignReportController {

    private final CampaignReports reports;
    private final RecipientReports recipients;

    public CampaignReportController(CampaignReports reports, RecipientReports recipients) {
        this.reports = reports;
        this.recipients = recipients;
    }

    @GetMapping
    @RequiresPermission("analytics.report.view")
    @Operation(
            summary = "Campaigns sent in the period (from and to included, in the time zone tz), totals and each day")
    public ApiResponse<CampaignReport> report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) UUID campaignId) {
        return ApiResponse.of(reports.report(ReportPeriod.of(from, to, tz), campaignId));
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @RequiresPermission("analytics.report.export")
    @Operation(summary = "The campaigns of the report as a CSV file")
    public void export(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) UUID campaignId,
            HttpServletResponse response)
            throws IOException {
        ReportPeriod p = ReportPeriod.of(from, to, tz);
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(
                "Content-Disposition", "attachment; filename=\"campaign-report-" + from + "-to-" + to + ".csv\"");
        Writer out = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        out.write('\uFEFF');
        reports.csv(p, campaignId, out);
        out.flush();
    }

    @GetMapping("/{campaignId}/recipients/overview")
    @RequiresPermission("analytics.report.view")
    @Operation(summary = "A sent campaign's name, recipients and links (with people and clicks), to filter by")
    public ApiResponse<Overview> overview(@PathVariable UUID campaignId) {
        return ApiResponse.of(recipients.overview(campaignId));
    }

    @GetMapping("/{campaignId}/recipients")
    @RequiresPermission("analytics.report.view")
    @Operation(
            summary = "Each recipient: sent, bounced, opened, clicked (and which links), unsubscribed;"
                    + " show ALL|OPENED|CLICKED|NOT_OPENED|BOUNCED|UNSUBSCRIBED|COMPLAINED, q (email), link (url)")
    public ApiResponse<List<RecipientRow>> recipients(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) String show,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String link,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100 || (q != null && q.length() > 200)) {
            throw invalid("page", "Page from 0, size 1 to 100, search up to 200 characters.");
        }
        return ApiResponse.page(recipients.recipients(campaignId, show(show), q, link, page, size));
    }

    @GetMapping(value = "/{campaignId}/recipients/export", produces = "text/csv")
    @RequiresPermission("analytics.report.export")
    @Operation(summary = "The recipients as a CSV file: one line per recipient and link clicked")
    public void exportRecipients(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) String show,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String link,
            @RequestParam(required = false) String tz,
            HttpServletResponse response)
            throws IOException {
        Show s = show(show);
        ZoneId zone = zone(tz);
        recipients.overview(campaignId); // 404 when never sent
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(
                "Content-Disposition", "attachment; filename=\"campaign-recipients-" + campaignId + ".csv\"");
        Writer out = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        out.write('\uFEFF');
        recipients.csv(campaignId, s, q, link, zone, out);
        out.flush();
    }

    private static Show show(String show) {
        if (show == null || show.isBlank()) {
            return Show.ALL;
        }
        try {
            return Show.valueOf(show.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid("show", "Show is ALL, OPENED, CLICKED, NOT_OPENED, BOUNCED, UNSUBSCRIBED or COMPLAINED.");
        }
    }

    private static ZoneId zone(String tz) {
        if (tz == null || tz.isBlank()) {
            return ZoneId.of("UTC");
        }
        try {
            return ZoneId.of(tz.trim());
        } catch (DateTimeException e) {
            throw invalid("tz", "Unknown time zone.");
        }
    }

    private static BadRequestException invalid(String field, String message) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY, message, List.of(new ApiFieldError(field, "INVALID_VALUE", message)));
    }
}
