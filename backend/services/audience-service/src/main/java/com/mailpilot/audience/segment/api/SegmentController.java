package com.mailpilot.audience.segment.api;

import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.segment.application.SegmentFields.FieldDef;
import com.mailpilot.audience.segment.application.SegmentRule;
import com.mailpilot.audience.segment.application.SegmentService;
import com.mailpilot.audience.segment.application.SegmentViews.CampaignOption;
import com.mailpilot.audience.segment.application.SegmentViews.Preview;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentContact;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentOption;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentRow;
import com.mailpilot.audience.segment.application.SegmentViews.SegmentView;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Segments (module.md 7): saved rules on contact attributes, custom fields, dates, location and list, group
 * and tag membership, combined with AND/OR in nested groups; dynamic or static.
 */
@RestController
@RequestMapping("/api/v1/audience/segments")
@Validated
@Tag(name = "Segments", description = "Contacts picked by rules")
public class SegmentController {

    private final SegmentService segments;

    public SegmentController(SegmentService segments) {
        this.segments = segments;
    }

    @GetMapping
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "Segments, page by page, with how many contacts match; q searches the name")
    public ApiResponse<List<SegmentRow>> list(
            @QuerySpec(
                            sortable = {"name", "createdAt", "updatedAt"},
                            filterable = {"kind"},
                            defaultSort = "name,asc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(segments.list(query));
    }

    @GetMapping("/all")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "Every segment by name, for pickers")
    public ApiResponse<List<SegmentOption>> all() {
        return ApiResponse.of(segments.options());
    }

    @GetMapping("/campaigns")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "Campaigns sent, latest first (at most 500), for engagement conditions")
    public ApiResponse<List<CampaignOption>> campaigns() {
        return ApiResponse.of(segments.campaigns());
    }

    @GetMapping("/fields")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "What conditions can look at, and how each may compare")
    public ApiResponse<List<FieldDef>> fields() {
        return ApiResponse.of(segments.fields());
    }

    public record PreviewRequest(@NotNull SegmentRule definition) {}

    @PostMapping("/preview")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "How many contacts some rules match, and the first of them; nothing is saved")
    public ApiResponse<Preview> preview(
            @Valid @RequestBody PreviewRequest r, @RequestParam(defaultValue = "10") @Min(0) @Max(50) int size) {
        return ApiResponse.of(segments.preview(r.definition(), size));
    }

    @GetMapping("/{id}")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "One segment with its rules and how many contacts match")
    public ApiResponse<SegmentView> get(@PathVariable UUID id) {
        return ApiResponse.of(segments.get(id));
    }

    @GetMapping("/{id}/contacts")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "The segment's contacts by email; q searches name, email and company")
    public ApiResponse<List<SegmentContact>> contacts(
            @PathVariable UUID id,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(segments.contacts(id, q, page, size));
    }

    @GetMapping("/{id}/activity")
    @RequiresPermission("audience.segment.view")
    @Operation(summary = "What happened to a segment, newest first; pass nextBefore as before for more")
    public ApiResponse<ActivityPage> activity(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.of(segments.activity(id, before, size));
    }

    public record SegmentRequest(
            @Size(max = 100) String name,
            @Size(max = 500) String description,
            @Size(max = 10) String kind,
            @NotNull SegmentRule definition) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.segment.create")
    @Operation(summary = "Create a segment; a static one takes its snapshot now")
    public ApiResponse<SegmentView> create(@Valid @RequestBody SegmentRequest r) {
        return ApiResponse.of(segments.create(r.name(), r.description(), r.kind(), r.definition()));
    }

    public record UpdateRequest(
            @NotNull @PositiveOrZero Long version,
            @Size(max = 100) String name,
            @Size(max = 500) String description,
            @Size(max = 10) String kind,
            @NotNull SegmentRule definition) {}

    @PutMapping("/{id}")
    @RequiresPermission("audience.segment.update")
    @Operation(summary = "Change a segment; new rules on a static segment take its snapshot again")
    public ApiResponse<SegmentView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(segments.update(id, r.version(), r.name(), r.description(), r.kind(), r.definition()));
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.segment.create")
    @Operation(summary = "Copy a segment, rules and all")
    public ApiResponse<SegmentView> copy(@PathVariable UUID id) {
        return ApiResponse.of(segments.copy(id));
    }

    @PostMapping("/{id}/refresh")
    @RequiresPermission("audience.segment.update")
    @Operation(summary = "Work out a static segment's contacts again from its rules")
    public ApiResponse<SegmentView> refresh(@PathVariable UUID id) {
        return ApiResponse.of(segments.refresh(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("audience.segment.delete")
    @Operation(summary = "Delete a segment for good; its contacts stay as they are")
    public void delete(@PathVariable UUID id) {
        segments.delete(id);
    }
}
