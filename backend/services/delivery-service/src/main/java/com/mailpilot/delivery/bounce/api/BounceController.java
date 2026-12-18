package com.mailpilot.delivery.bounce.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.bounce.application.BounceQueries;
import com.mailpilot.delivery.bounce.application.BounceViews.BounceView;
import com.mailpilot.delivery.bounce.application.BounceViews.DomainRates;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bounces and complaints (T-01). */
@RestController
@RequestMapping("/api/v1/delivery/bounces")
@Validated
@Tag(name = "Bounces", description = "Bounces and spam complaints, and each From domain's rates")
public class BounceController {

    private final BounceQueries bounces;

    public BounceController(BounceQueries bounces) {
        this.bounces = bounces;
    }

    @GetMapping
    @RequiresPermission("deliverability.domain.view")
    @Operation(summary = "Bounces and complaints, latest first; kind HARD|SOFT|BLOCKED|COMPLAINT")
    public ApiResponse<List<BounceView>> list(
            @RequestParam(required = false) @Pattern(regexp = "(?i)HARD|SOFT|BLOCKED|COMPLAINT") String kind,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(bounces.list(page, size, kind, q));
    }

    @GetMapping("/rates")
    @RequiresPermission("deliverability.domain.view")
    @Operation(summary = "Each From domain's bounces and complaints over the last 30 days")
    public ApiResponse<List<DomainRates>> rates() {
        return ApiResponse.of(bounces.rates());
    }
}
