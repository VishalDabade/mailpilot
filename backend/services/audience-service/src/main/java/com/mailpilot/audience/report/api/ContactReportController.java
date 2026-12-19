package com.mailpilot.audience.report.api;

import com.mailpilot.audience.report.application.ContactReports;
import com.mailpilot.audience.report.application.ContactReports.AudienceRow;
import com.mailpilot.audience.report.application.ContactReports.ContactReport;
import com.mailpilot.audience.report.application.ContactReports.Filter;
import com.mailpilot.audience.report.application.ReportPeriod;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Pattern;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Contact, list and group reports (T-03). */
@RestController
@RequestMapping("/api/v1/audience/reports")
@Validated
@Tag(name = "Reports", description = "Contact growth and activity, lists and groups")
public class ContactReportController {

    private static final String SOURCES = "MANUAL|IMPORT|FORM|API";

    private final ContactReports reports;

    public ContactReportController(ContactReports reports) {
        this.reports = reports;
    }

    @GetMapping("/contacts")
    @RequiresPermission("analytics.report.view")
    @Operation(summary = "Contacts: now, added, deleted, unsubscribed, active, each day and by source")
    public ApiResponse<ContactReport> contacts(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) @Pattern(regexp = SOURCES) String source,
            @RequestParam(required = false) UUID listId,
            @RequestParam(required = false) UUID groupId) {
        return ApiResponse.of(reports.contacts(ReportPeriod.of(from, to, tz), new Filter(source, listId, groupId)));
    }

    @GetMapping("/lists")
    @RequiresPermission("analytics.report.view")
    @Operation(summary = "Each list: members, added in the period, active members, emails opened, links clicked")
    public ApiResponse<List<AudienceRow>> lists(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz) {
        return ApiResponse.of(reports.lists(ReportPeriod.of(from, to, tz)));
    }

    @GetMapping("/groups")
    @RequiresPermission("analytics.report.view")
    @Operation(summary = "Each group: members, added in the period, active members, emails opened, links clicked")
    public ApiResponse<List<AudienceRow>> groups(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz) {
        return ApiResponse.of(reports.groups(ReportPeriod.of(from, to, tz)));
    }

    @GetMapping(value = "/contacts/export", produces = "text/csv")
    @RequiresPermission("analytics.report.export")
    @Operation(summary = "Contacts each day of the period as a CSV file")
    public void contactsCsv(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) @Pattern(regexp = SOURCES) String source,
            @RequestParam(required = false) UUID listId,
            @RequestParam(required = false) UUID groupId,
            HttpServletResponse response)
            throws IOException {
        ReportPeriod p = ReportPeriod.of(from, to, tz);
        Writer out = csv(response, "contact-report", from, to);
        reports.contactsCsv(p, new Filter(source, listId, groupId), out);
        out.flush();
    }

    @GetMapping(value = "/lists/export", produces = "text/csv")
    @RequiresPermission("analytics.report.export")
    @Operation(summary = "The list report as a CSV file")
    public void listsCsv(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz,
            HttpServletResponse response)
            throws IOException {
        List<AudienceRow> rows = reports.lists(ReportPeriod.of(from, to, tz));
        Writer out = csv(response, "list-report", from, to);
        reports.audiencesCsv(rows, "List", out);
        out.flush();
    }

    @GetMapping(value = "/groups/export", produces = "text/csv")
    @RequiresPermission("analytics.report.export")
    @Operation(summary = "The group report as a CSV file")
    public void groupsCsv(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz,
            HttpServletResponse response)
            throws IOException {
        List<AudienceRow> rows = reports.groups(ReportPeriod.of(from, to, tz));
        Writer out = csv(response, "group-report", from, to);
        reports.audiencesCsv(rows, "Group", out);
        out.flush();
    }

    private static Writer csv(HttpServletResponse response, String name, LocalDate from, LocalDate to)
            throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(
                "Content-Disposition", "attachment; filename=\"" + name + "-" + from + "-to-" + to + ".csv\"");
        Writer out = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        out.write('\uFEFF');
        return out;
    }
}
