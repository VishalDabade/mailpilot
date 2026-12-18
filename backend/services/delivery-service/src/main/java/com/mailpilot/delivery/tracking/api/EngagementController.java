package com.mailpilot.delivery.tracking.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.tracking.application.TrackingQueries;
import com.mailpilot.delivery.tracking.application.TrackingQueries.EngagementView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Opens and clicks of a campaign (T-02). */
@RestController
@RequestMapping("/api/v1/delivery/campaigns/{campaignId}")
@Tag(name = "Sending", description = "Campaign sends and their log")
public class EngagementController {

    private final TrackingQueries tracking;

    public EngagementController(TrackingQueries tracking) {
        this.tracking = tracking;
    }

    @GetMapping("/engagement")
    @RequiresPermission("campaign.campaign.view")
    @Operation(summary = "Opens and clicks: people and totals, machines apart, links, devices, browsers, countries")
    public ApiResponse<EngagementView> engagement(@PathVariable UUID campaignId) {
        return ApiResponse.of(tracking.engagement(campaignId));
    }
}
