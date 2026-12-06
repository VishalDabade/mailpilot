package com.mailpilot.platform.plan.api;

import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.plan.application.PlanCatalogService;
import com.mailpilot.platform.plan.application.PlanCatalogService.PlanView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public plan catalogue; any signed-in caller. */
@RestController
@RequestMapping("/api/v1/platform/plans")
public class PlanController {

    private final PlanCatalogService plans;

    public PlanController(PlanCatalogService plans) {
        this.plans = plans;
    }

    @GetMapping
    public ApiResponse<List<PlanView>> list() {
        return ApiResponse.of(plans.publicPlans());
    }
}
