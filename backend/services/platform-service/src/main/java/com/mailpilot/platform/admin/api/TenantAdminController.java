package com.mailpilot.platform.admin.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.admin.application.TenantAdministration;
import com.mailpilot.platform.admin.application.TenantAdministration.TenantDetail;
import com.mailpilot.platform.admin.application.TenantAdministration.TenantRow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform console: companies (module 1.2). Platform users only ({@code platform.*}). */
@RestController
@RequestMapping("/api/v1/platform/admin/tenants")
public class TenantAdminController {

    private final TenantAdministration tenants;

    public TenantAdminController(TenantAdministration tenants) {
        this.tenants = tenants;
    }

    @GetMapping
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<List<TenantRow>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ApiResponse.page(
                tenants.list(search, status, PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100))));
    }

    @GetMapping("/{id}")
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<TenantDetail> get(@PathVariable UUID id) {
        return ApiResponse.of(tenants.get(id));
    }

    @PostMapping("/{id}:suspend")
    @RequiresPermission("platform.tenant.manage")
    public ApiResponse<TenantDetail> suspend(@PathVariable UUID id, @RequestBody ReasonRequest request) {
        return ApiResponse.of(tenants.suspend(id, request.reason()));
    }

    @PostMapping("/{id}:reactivate")
    @RequiresPermission("platform.tenant.manage")
    public ApiResponse<TenantDetail> reactivate(@PathVariable UUID id) {
        return ApiResponse.of(tenants.reactivate(id));
    }

    @PostMapping("/{id}:close")
    @RequiresPermission("platform.tenant.manage")
    public ApiResponse<TenantDetail> close(@PathVariable UUID id, @RequestBody ReasonRequest request) {
        return ApiResponse.of(tenants.close(id, request.reason()));
    }

    @PostMapping("/{id}/subscription:change-plan")
    @RequiresPermission("platform.tenant.manage")
    public ApiResponse<TenantDetail> changePlan(@PathVariable UUID id, @Valid @RequestBody ChangePlanRequest request) {
        return ApiResponse.of(tenants.changePlan(id, request.planId()));
    }

    @PostMapping("/{id}/subscription:extend-trial")
    @RequiresPermission("platform.tenant.manage")
    public ApiResponse<TenantDetail> extendTrial(
            @PathVariable UUID id, @Valid @RequestBody ExtendTrialRequest request) {
        return ApiResponse.of(tenants.extendTrial(id, request.days()));
    }

    public record ReasonRequest(String reason) {}

    public record ChangePlanRequest(@NotNull(message = "Choose a plan.") UUID planId) {}

    public record ExtendTrialRequest(
            @Min(value = 1, message = "Extend by at least 1 day.")
                    @Max(value = 90, message = "Extend by at most 90 days.")
                    int days) {}
}
