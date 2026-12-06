package com.mailpilot.platform.usage.api;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.platform.usage.application.UsageService;
import com.mailpilot.platform.usage.application.UsageService.MetricUsage;
import com.mailpilot.platform.usage.application.UsageService.Reservation;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Usage against plan limits (modules 5.6, 2.5). */
@RestController
public class UsageController {

    private final UsageService usage;

    public UsageController(UsageService usage) {
        this.usage = usage;
    }

    public record ReserveRequest(String metric, Long amount, String reference, Long ttlSeconds) {}

    public record ConfirmRequest(Long used) {}

    /** The caller's company: limits, use and what is left. */
    @GetMapping("/api/v1/platform/usage")
    @RequiresPermission("usage.view")
    public ApiResponse<List<MetricUsage>> mine() {
        return ApiResponse.of(usage.snapshot());
    }

    /** Platform console: one company's usage. */
    @GetMapping("/api/v1/platform/admin/tenants/{id}/usage")
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<List<MetricUsage>> ofTenant(@PathVariable UUID id) {
        UUID actor = MailPilotSecurity.currentUser().userId();
        try (TenantContext.Scope ignored = TenantContext.bind(id, null, actor)) {
            return ApiResponse.of(usage.snapshot());
        }
    }

    /** MailPilot services hold quota before bulk work (sending, imports, API batches). */
    @PostMapping("/api/v1/platform/usage/reservations")
    @RequiresPermission("usage.reserve")
    public ApiResponse<Reservation> reserve(@RequestBody ReserveRequest request) {
        if (request.amount() == null) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Give an amount.");
        }
        return ApiResponse.of(usage.reserve(
                request.metric(),
                request.amount(),
                request.reference(),
                request.ttlSeconds() == null ? null : Duration.ofSeconds(request.ttlSeconds())));
    }

    @PostMapping("/api/v1/platform/usage/reservations/{reference}:confirm")
    @RequiresPermission("usage.reserve")
    public ApiResponse<Reservation> confirm(@PathVariable String reference, @RequestBody ConfirmRequest request) {
        if (request.used() == null) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Give the amount used.");
        }
        return ApiResponse.of(usage.confirm(reference, request.used()));
    }

    @PostMapping("/api/v1/platform/usage/reservations/{reference}:release")
    @RequiresPermission("usage.reserve")
    public ApiResponse<Reservation> release(@PathVariable String reference) {
        return ApiResponse.of(usage.release(reference));
    }
}
