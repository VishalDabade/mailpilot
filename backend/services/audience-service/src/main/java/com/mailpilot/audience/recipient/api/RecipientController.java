package com.mailpilot.audience.recipient.api;

import com.mailpilot.audience.recipient.application.OverviewService;
import com.mailpilot.audience.recipient.application.OverviewService.Overview;
import com.mailpilot.audience.recipient.application.RecipientService;
import com.mailpilot.audience.recipient.application.RecipientViews.Recipient;
import com.mailpilot.audience.recipient.application.RecipientViews.RecipientCount;
import com.mailpilot.audience.recipient.application.RecipientViews.Selection;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Who an email to some lists and groups reaches, and the numbers of one group or list. */
@RestController
@RequestMapping("/api/v1/audience")
@Validated
@Tag(name = "Recipients", description = "Recipient counts and previews, and group and list overviews")
public class RecipientController {

    private final RecipientService recipients;
    private final OverviewService overviews;

    public RecipientController(RecipientService recipients, OverviewService overviews) {
        this.recipients = recipients;
        this.overviews = overviews;
    }

    public record SelectionRequest(
            @Size(max = 20) List<UUID> lists,
            @Size(max = 20) List<UUID> groups,
            @Size(max = 20) List<UUID> excludeLists,
            @Size(max = 20) List<UUID> excludeGroups,
            @Size(max = 20) List<UUID> segments,
            @Size(max = 20) List<UUID> excludeSegments) {

        Selection selection() {
            return new Selection(lists, groups, excludeLists, excludeGroups, segments, excludeSegments);
        }
    }

    @PostMapping("/recipients/count")
    @RequiresPermission("audience.contact.view")
    @Operation(
            summary = "How many contacts an email to these lists and groups reaches: each once, less the excluded"
                    + " lists and groups, subscribed only; with why the others are left out")
    public ApiResponse<RecipientCount> count(@Valid @RequestBody SelectionRequest r) {
        return ApiResponse.of(recipients.count(r.selection()));
    }

    @PostMapping("/recipients/preview")
    @RequiresPermission("audience.contact.view")
    @Operation(summary = "The contacts who will receive, by email address, page by page; q searches them")
    public ApiResponse<List<Recipient>> preview(
            @Valid @RequestBody SelectionRequest r,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(recipients.preview(r.selection(), q, page, size));
    }

    @GetMapping("/groups/{id}/overview")
    @RequiresPermission("audience.group.view")
    @Operation(summary = "A group's contacts by status and source, who would receive, and its growth")
    public ApiResponse<Overview> groupOverview(@PathVariable UUID id, @RequestParam(defaultValue = "30") int days) {
        return ApiResponse.of(overviews.group(id, days));
    }

    @GetMapping("/lists/{id}/overview")
    @RequiresPermission("audience.list.view")
    @Operation(summary = "A list's contacts by status and source, who would receive, and its growth")
    public ApiResponse<Overview> listOverview(@PathVariable UUID id, @RequestParam(defaultValue = "30") int days) {
        return ApiResponse.of(overviews.list(id, days));
    }
}
