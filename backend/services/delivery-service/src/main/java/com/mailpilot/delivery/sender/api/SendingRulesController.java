package com.mailpilot.delivery.sender.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.sender.application.SendingRules;
import com.mailpilot.delivery.sender.application.SendingRules.RulesView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sending rules: whether senders need a verified domain (optional by default). */
@RestController
@RequestMapping("/api/v1/delivery/sending-rules")
@Validated
@Tag(name = "Sending rules", description = "Whether senders need a verified domain")
public class SendingRulesController {

    private final SendingRules rules;

    public SendingRulesController(SendingRules rules) {
        this.rules = rules;
    }

    @GetMapping
    @RequiresPermission({
        "deliverability.sender.view",
        "deliverability.domain.view",
        "deliverability.settings.update",
        "campaign.campaign.update",
        "design.template.test"
    })
    @Operation(summary = "The sending rules")
    public ApiResponse<RulesView> get() {
        return ApiResponse.of(rules.get());
    }

    /** A part left out (null) stays as it is. */
    public record RulesRequest(Boolean requireVerifiedDomain, Boolean trackOpens, Boolean trackClicks) {}

    @PutMapping
    @RequiresPermission("deliverability.settings.update")
    @Operation(summary = "Change the sending rules: domain verification for senders, open and click tracking")
    public ApiResponse<RulesView> change(@Valid @RequestBody RulesRequest r) {
        return ApiResponse.of(rules.change(r.requireVerifiedDomain(), r.trackOpens(), r.trackClicks()));
    }
}
