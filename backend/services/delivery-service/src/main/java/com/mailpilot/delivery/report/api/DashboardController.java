package com.mailpilot.delivery.report.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.report.application.DeliveryDashboard;
import com.mailpilot.delivery.report.application.DeliveryDashboard.Overview;
import com.mailpilot.delivery.report.application.DeliverySetup;
import com.mailpilot.delivery.report.application.DeliverySetup.Status;
import com.mailpilot.delivery.report.application.ReportPeriod;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard's sending figures (T-04). */
@RestController
@RequestMapping("/api/v1/delivery/dashboard")
@Tag(name = "Dashboard", description = "Sending figures for the dashboard")
public class DashboardController {

    private final DeliveryDashboard dashboard;
    private final DeliverySetup setup;

    public DashboardController(DeliveryDashboard dashboard, DeliverySetup setup) {
        this.dashboard = dashboard;
        this.setup = setup;
    }

    @GetMapping("/setup")
    @RequiresPermission("dashboard.overview.view")
    @Operation(
            summary = "First-time setup (T-05): providers, domains, senders, test emails and campaigns sent, and"
                    + " whether the tracking address can be reached by contacts")
    public ApiResponse<Status> setup() {
        return ApiResponse.of(setup.status());
    }

    @GetMapping
    @RequiresPermission("dashboard.overview.view")
    @Operation(
            summary = "Sent, delivered, open, click, bounce and unsubscribe figures of the period (from and to"
                    + " included, in the time zone tz), each day, and the emails sent this month")
    public ApiResponse<Overview> overview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String tz) {
        return ApiResponse.of(dashboard.overview(ReportPeriod.of(from, to, tz)));
    }
}
