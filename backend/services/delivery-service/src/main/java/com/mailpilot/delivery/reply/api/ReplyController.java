package com.mailpilot.delivery.reply.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.reply.application.ReplyAnswers;
import com.mailpilot.delivery.reply.application.ReplyService;
import com.mailpilot.delivery.reply.application.ReplyViews.AnswerInput;
import com.mailpilot.delivery.reply.application.ReplyViews.Candidate;
import com.mailpilot.delivery.reply.application.ReplyViews.Design;
import com.mailpilot.delivery.reply.application.ReplyViews.Filters;
import com.mailpilot.delivery.reply.application.ReplyViews.ReassignInput;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyDetail;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyRow;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplySummary;
import com.mailpilot.delivery.reply.application.ReplyViews.TemplateInput;
import com.mailpilot.delivery.reply.application.SentMail;
import com.mailpilot.delivery.reply.application.SentMail.SentDetail;
import com.mailpilot.delivery.reply.application.SentMail.SentRow;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Replies to campaign emails, read from the bounce mailboxes. Seeing a reply is reading it, so marking it
 * read or unread (for oneself) and choosing the campaign it answers need only {@code campaign.reply.view};
 * answering it needs {@code campaign.reply.send}.
 */
@RestController
@RequestMapping("/api/v1/delivery/replies")
@Validated
@Tag(name = "Replies", description = "Replies to campaign emails, from the senders' mailboxes")
public class ReplyController {

    private final ReplyService replies;
    private final ReplyAnswers answers;
    private final SentMail sent;

    public ReplyController(ReplyService replies, ReplyAnswers answers, SentMail sent) {
        this.replies = replies;
        this.answers = answers;
        this.sent = sent;
    }

    @GetMapping
    @RequiresPermission(ReplyService.VIEW)
    @Operation(
            summary = "Replies, latest first; unread=true for unopened only, auto=false hides automatic replies,"
                    + " autoOnly=true shows only them")
    public ApiResponse<List<ReplyRow>> list(
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(required = false) UUID mailboxId,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "true") boolean auto,
            @RequestParam(defaultValue = "false") boolean autoOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return ApiResponse.page(replies.list(q, mailboxId, campaignId, unread, auto, autoOnly, page, size));
    }

    @GetMapping("/sent")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(
            summary = "Sent folder: campaign emails sent to contacts and answers sent from MailPilot, newest first;"
                    + " mailboxId for one sender mailbox, contactId for one contact")
    public ApiResponse<List<SentRow>> sent(
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(required = false) UUID mailboxId,
            @RequestParam(required = false) UUID contactId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return ApiResponse.page(sent.list(q, mailboxId, contactId, page, size));
    }

    @GetMapping("/sent/{messageId}")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "One sent campaign email as its contact got it (unsubscribe link disabled), with its replies")
    public ApiResponse<SentDetail> sentEmail(@PathVariable UUID messageId) {
        return ApiResponse.of(sent.get(messageId));
    }

    @GetMapping("/{id}/original")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "The campaign email a reply answers, as its contact got it: the start of the conversation")
    public ApiResponse<SentDetail> original(@PathVariable UUID id) {
        return ApiResponse.of(sent.original(id));
    }

    @GetMapping("/summary")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "How many replies the caller has not opened yet (automatic replies left out)")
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
    @Operation(summary = "Mark the reply read, for the caller")
    public ApiResponse<ReplyRow> read(@PathVariable UUID id) {
        return ApiResponse.of(replies.markRead(id, true));
    }

    @DeleteMapping("/{id}/read")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Mark the reply unread again, for the caller")
    public ApiResponse<ReplyRow> unread(@PathVariable UUID id) {
        return ApiResponse.of(replies.markRead(id, false));
    }

    @GetMapping("/{id}/candidates")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Campaign emails sent to the person who replied, that the reply can be moved to")
    public ApiResponse<List<Candidate>> candidates(@PathVariable UUID id) {
        return ApiResponse.of(replies.candidates(id));
    }

    @PutMapping("/{id}/campaign")
    @RequiresPermission(ReplyService.VIEW)
    @Operation(summary = "Choose the campaign email the reply answers")
    public ApiResponse<ReplyDetail> reassign(@PathVariable UUID id, @RequestBody ReassignInput in) {
        return ApiResponse.of(replies.reassign(id, in));
    }

    @PostMapping("/{id}/template")
    @RequiresPermission(ReplyAnswers.SEND)
    @Operation(summary = "An email template made ready for the answer: filled in for the contact, and cleaned")
    public ApiResponse<Design> template(@PathVariable UUID id, @RequestBody TemplateInput in) {
        return ApiResponse.of(answers.template(id, in));
    }

    @PostMapping("/{id}/answer")
    @RequiresPermission(ReplyAnswers.SEND)
    @Operation(summary = "Send an answer to the person who replied, in the same conversation")
    public ApiResponse<ReplyDetail> answer(@PathVariable UUID id, @RequestBody AnswerInput in) {
        return ApiResponse.of(answers.answer(id, in));
    }
}
