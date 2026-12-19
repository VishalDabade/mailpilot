package com.mailpilot.audience.report.api;

import com.mailpilot.audience.report.application.AudienceDashboard;
import com.mailpilot.audience.report.application.AudienceDashboard.Overview;
import com.mailpilot.audience.report.application.ReportPeriod;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard's contact figures (T-04). */
@RestController
@RequestMapping("/api/v1/audience/dashboard")
@Tag(name = "Dashboard", description = "Contact figures for the dashboard")
public class DashboardController {

    private final AudienceDashboard dashboard;

    public DashboardController(AudienceDashboard dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping
    @RequiresPermission("dashboard.overview.view")
    @Operation(
            summary = "Contacts now and by status, added, unsubscribed and active in the period (from and to"
                    + " included, in the time zone tz), growth each day, and the latest contact activity (only"
                    + " with audience.contact.view)")
    public ApiResponse<Overview> overview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz) {
        return ApiResponse.of(dashboard.overview(ReportPeriod.of(from, to, tz)));
    }
}
