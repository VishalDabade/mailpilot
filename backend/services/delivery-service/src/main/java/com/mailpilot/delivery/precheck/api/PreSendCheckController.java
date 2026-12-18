package com.mailpilot.delivery.precheck.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.precheck.application.PreSendCheckService;
import com.mailpilot.delivery.precheck.application.PreSendViews.Input;
import com.mailpilot.delivery.precheck.application.PreSendViews.Report;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Checks before sending a campaign (D-05). */
@RestController
@RequestMapping("/api/v1/delivery/pre-send-checks")
@Validated
@Tag(name = "Checks before sending", description = "Subject, sender, content, links, images and spam signs")
public class PreSendCheckController {

    private final PreSendCheckService checks;

    public PreSendCheckController(PreSendCheckService checks) {
        this.checks = checks;
    }

    public record CheckRequest(
            @Size(max = 1_200_000) String html,
            @Size(max = 500) String subject,
            @Size(max = 500) String previewText,
            UUID senderId) {}

    @PostMapping
    @RequiresPermission("campaign.campaign.update")
    @Operation(summary = "Check an email before sending it: what to fix, and what is worth a look")
    public ApiResponse<Report> check(@Valid @RequestBody CheckRequest r) {
        return ApiResponse.of(checks.check(new Input(r.html(), r.subject(), r.previewText(), r.senderId())));
    }
}
