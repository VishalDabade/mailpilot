package com.mailpilot.delivery.reply.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.reply.application.ReplyService;
import com.mailpilot.delivery.reply.application.ReplyViews.Filters;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyDetail;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyRow;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplySummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Replies to campaign emails, read from the bounce mailboxes. Seeing a reply is reading it, so marking it
 * read or unread needs only {@code campaign.reply.view}.
 */
@RestController
@RequestMapping("/api/v1/delivery/replies")
@Validated
@Tag(name = "Replies", description = "Replies to campaign emails, from the senders' mailboxes")
public class ReplyController {

    private final ReplyService replies;

    public ReplyController(ReplyService replies) {
        this.replies = replies;
    }

    @GetMapping
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Replies, latest first; unread=true for unopened only, auto=false hides automatic replies")
    public ApiResponse<List<ReplyRow>> list(
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(required = false) UUID mailboxId,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "true") boolean auto,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return ApiResponse.page(replies.list(q, mailboxId, campaignId, unread, auto, page, size));
    }

    @GetMapping("/summary")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "How many replies nobody has opened yet (automatic replies left out)")
    public ApiResponse<ReplySummary> summary() {
        return ApiResponse.of(replies.summary());
    }

    @GetMapping("/filters")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Mailboxes and campaigns that have replies, to filter by")
    public ApiResponse<Filters> filters() {
        return ApiResponse.of(replies.filters());
    }

    @GetMapping("/{id}")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "One reply with its text, HTML (show only sandboxed) and attachment names")
    public ApiResponse<ReplyDetail> get(@PathVariable UUID id) {
        return ApiResponse.of(replies.get(id));
    }

    @PutMapping("/{id}/read")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Mark the reply read")
    public ApiResponse<ReplyRow> read(@PathVariable UUID id) {
        return ApiResponse.of(replies.markRead(id, true));
    }

    @DeleteMapping("/{id}/read")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Mark the reply unread again")
    public ApiResponse<ReplyRow> unread(@PathVariable UUID id) {
        return ApiResponse.of(replies.markRead(id, false));
    }
}
