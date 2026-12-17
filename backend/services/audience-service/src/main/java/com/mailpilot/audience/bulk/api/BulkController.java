package com.mailpilot.audience.bulk.api;

import com.mailpilot.audience.bulk.application.BulkRunner;
import com.mailpilot.audience.bulk.application.BulkService;
import com.mailpilot.audience.bulk.application.BulkViews.BulkInput;
import com.mailpilot.audience.bulk.application.BulkViews.BulkView;
import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bulk actions on contacts (module.md 4, 5, 6: bulk select, update and delete; bulk assignment to lists
 * and groups). Up to 1,000 contacts are changed in the answer; larger actions run in the background
 * and notify their owner.
 */
@RestController
@RequestMapping("/api/v1/audience/contacts/bulk")
@Validated
@Tag(name = "Bulk actions", description = "Change many contacts at once")
public class BulkController {

    private static final String BULK = "audience.contact.bulk_update";

    private final BulkService bulks;
    private final BulkRunner runner;

    public BulkController(BulkService bulks, BulkRunner runner) {
        this.bulks = bulks;
        this.runner = runner;
    }

    public record BulkRequest(
            @NotBlank @Size(max = 20) String action,
            @Size(max = 10) Map<String, Object> params,
            @Size(max = 1000) List<UUID> contactIds) {

        BulkInput input() {
            return new BulkInput(action, params, contactIds);
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(BULK)
    @Operation(
            summary = "Change many contacts at once",
            description = "Which contacts: contactIds in the body (up to 1,000), or every contact the contact"
                    + " list's query parameters (filter, q, cf) find, up to 100,000. Actions: STATUS, ADD_TAGS,"
                    + " REMOVE_TAGS, SET_FIELD, OWNER (also audience.contact.assign), DELETE (also"
                    + " audience.contact.delete), ADD_TO_LIST, REMOVE_FROM_LIST, MOVE_TO_LIST, ADD_TO_GROUP,"
                    + " REMOVE_FROM_GROUP, MOVE_TO_GROUP. Up to 1,000 contacts the answer is the finished"
                    + " action (DONE); larger ones are QUEUED.")
    public ApiResponse<BulkView> start(
            @QuerySpec(
                            filterable = {
                                "status",
                                "source",
                                "country",
                                "tagId",
                                "listId",
                                "groupId",
                                "ownerId",
                                "createdAt",
                                "updatedAt"
                            },
                            searchable = true)
                    PageQuery query,
            @RequestParam(name = "cf", required = false) List<String> custom,
            @Valid @RequestBody BulkRequest r) {
        BulkView started = bulks.start(r.input(), query, CustomFilter.parse(custom));
        if (started.total() <= BulkService.AT_ONCE) {
            runner.runNow(started.id());
            return ApiResponse.of(bulks.get(started.id()));
        }
        return ApiResponse.of(started);
    }

    @GetMapping
    @RequiresPermission(BULK)
    @Operation(summary = "Past and running bulk actions, newest first")
    public ApiResponse<List<BulkView>> history(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(bulks.history(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission(BULK)
    @Operation(summary = "One bulk action, with its progress")
    public ApiResponse<BulkView> get(@PathVariable UUID id) {
        return ApiResponse.of(bulks.get(id));
    }

    @PostMapping("/{id}/cancel")
    @RequiresPermission(BULK)
    @Operation(summary = "Stop a bulk action after its current batch; what is done stays done")
    public ApiResponse<BulkView> cancel(@PathVariable UUID id) {
        return ApiResponse.of(bulks.cancel(id));
    }
}
