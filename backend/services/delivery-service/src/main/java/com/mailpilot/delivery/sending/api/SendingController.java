package com.mailpilot.delivery.sending.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.sending.application.SendingQueries;
import com.mailpilot.delivery.sending.application.SendingViews.MessageView;
import com.mailpilot.delivery.sending.application.SendingViews.SendView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** How a campaign's send goes, and its sending log (D-04). */
@RestController
@RequestMapping("/api/v1/delivery/campaigns/{campaignId}")
@Validated
@Tag(name = "Sending", description = "Campaign sends and their log")
public class SendingController {

    private final SendingQueries sending;

    public SendingController(SendingQueries sending) {
        this.sending = sending;
    }

    @GetMapping("/send")
    @RequiresPermission("campaign.campaign.view")
    @Operation(summary = "The campaign's send: status and counts")
    public ApiResponse<SendView> send(@PathVariable UUID campaignId) {
        return ApiResponse.of(sending.send(campaignId));
    }

    @GetMapping("/messages")
    @RequiresPermission("campaign.campaign.view")
    @Operation(
            summary =
                    "The sending log, last changed first; status QUEUED|SENDING|SENT|DEFERRED|FAILED|BOUNCED|COMPLAINED")
    public ApiResponse<List<MessageView>> messages(
            @PathVariable UUID campaignId,
            @RequestParam(required = false)
                    @Pattern(regexp = "(?i)QUEUED|SENDING|SENT|DEFERRED|FAILED|BOUNCED|COMPLAINED|CANCELLED")
                    String status,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(sending.log(campaignId, status, q, page, size));
    }
}
