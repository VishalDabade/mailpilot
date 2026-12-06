package com.mailpilot.platform.admin.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.admin.application.PlanAdministration;
import com.mailpilot.platform.admin.application.PlanAdministration.Catalogue;
import com.mailpilot.platform.admin.application.PlanAdministration.PlanDetail;
import com.mailpilot.platform.admin.application.PlanAdministration.PlanInput;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Platform console: plans, limits and features (module 1.3). */
@RestController
@RequestMapping("/api/v1/platform/admin/plans")
public class PlanAdminController {

    private final PlanAdministration plans;

    public PlanAdminController(PlanAdministration plans) {
        this.plans = plans;
    }

    /** Every platform role can read plans (to see and change a company's plan). */
    @GetMapping
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<List<PlanDetail>> list() {
        return ApiResponse.of(plans.list());
    }

    @GetMapping("/catalogue")
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<Catalogue> catalogue() {
        return ApiResponse.of(plans.catalogue());
    }

    @GetMapping("/{id}")
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<PlanDetail> get(@PathVariable UUID id) {
        return ApiResponse.of(plans.get(id));
    }

    @PostMapping
    @RequiresPermission("platform.plan.manage")
    public ResponseEntity<ApiResponse<PlanDetail>> create(@RequestBody PlanInput request) {
        PlanDetail created = plans.create(request);
        return ResponseEntity.created(URI.create("/api/v1/platform/admin/plans/" + created.id()))
                .body(ApiResponse.of(created));
    }

    @PutMapping("/{id}")
    @RequiresPermission("platform.plan.manage")
    public ApiResponse<PlanDetail> update(@PathVariable UUID id, @RequestBody PlanInput request) {
        return ApiResponse.of(plans.update(id, request));
    }

    @PostMapping("/{id}:archive")
    @RequiresPermission("platform.plan.manage")
    public ApiResponse<PlanDetail> archive(@PathVariable UUID id) {
        return ApiResponse.of(plans.archive(id));
    }

    @PostMapping("/{id}:restore")
    @RequiresPermission("platform.plan.manage")
    public ApiResponse<PlanDetail> restore(@PathVariable UUID id) {
        return ApiResponse.of(plans.restore(id));
    }
}
