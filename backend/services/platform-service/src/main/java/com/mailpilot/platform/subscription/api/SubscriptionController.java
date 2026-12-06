package com.mailpilot.platform.subscription.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.subscription.application.SubscriptionService;
import com.mailpilot.platform.subscription.application.SubscriptionService.SubscriptionView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's tenant subscription (module 5.1). */
@RestController
@RequestMapping("/api/v1/platform/subscription")
public class SubscriptionController {

    private final SubscriptionService subscriptions;

    public SubscriptionController(SubscriptionService subscriptions) {
        this.subscriptions = subscriptions;
    }

    @GetMapping
    @RequiresPermission("billing.view")
    public ApiResponse<SubscriptionView> current() {
        return ApiResponse.of(subscriptions.current());
    }
}
