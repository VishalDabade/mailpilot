package com.mailpilot.audience.list.api;

import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.list.application.ListService;
import com.mailpilot.audience.list.application.ListViews.AddResult;
import com.mailpilot.audience.list.application.ListViews.DeletedList;
import com.mailpilot.audience.list.application.ListViews.ListOption;
import com.mailpilot.audience.list.application.ListViews.ListRow;
import com.mailpilot.audience.list.application.ListViews.ListView;
import com.mailpilot.audience.list.application.ListViews.MoveResult;
import com.mailpilot.audience.list.application.ListViews.RemoveResult;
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
 * Lists (module.md 5): create, rename, delete and restore lists, and add, remove or move their contacts.
 * A list's contacts are read from the contact list with the filter {@code listId:eq:<id>}.
 */
@RestController
@RequestMapping("/api/v1/audience/lists")
@Validated
@Tag(name = "Lists", description = "Lists of contacts kept by hand or by import")
public class ListController {

    private final ListService lists;

    public ListController(ListService lists) {
        this.lists = lists;
    }

    @GetMapping
    @RequiresPermission("audience.list.view")
    @Operation(summary = "Lists, page by page, with how many contacts each has; q searches the name")
    public ApiResponse<List<ListRow>> list(
            @QuerySpec(
                            sortable = {"name", "createdAt", "updatedAt"},
                            filterable = {"ownerId"},
                            defaultSort = "name,asc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(lists.list(query));
    }

    @GetMapping("/all")
    @RequiresPermission("audience.list.view")
    @Operation(summary = "Every list by name, for pickers; editable=true keeps only lists the caller may change")
    public ApiResponse<List<ListOption>> all(@RequestParam(defaultValue = "false") boolean editable) {
        return ApiResponse.of(lists.options(editable));
    }

    @GetMapping("/deleted")
    @RequiresPermission("audience.list.delete")
    @Operation(summary = "Deleted lists that can still be restored, newest first")
    public ApiResponse<List<DeletedList>> deleted(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(lists.deleted(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission("audience.list.view")
    @Operation(summary = "One list, with how many contacts it has")
    public ApiResponse<ListView> get(@PathVariable UUID id) {
        return ApiResponse.of(lists.get(id));
    }

    public record ListRequest(@Size(max = 100) String name, @Size(max = 500) String description) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.list.create")
    @Operation(summary = "Create a list; names are unique, case ignored")
    public ApiResponse<ListView> create(@Valid @RequestBody ListRequest r) {
        return ApiResponse.of(lists.create(r.name(), r.description()));
    }

    public record UpdateRequest(
            @NotNull @PositiveOrZero Long version, @Size(max = 100) String name, @Size(max = 500) String description) {}

    @PutMapping("/{id}")
    @RequiresPermission("audience.list.update")
    @Operation(summary = "Rename a list or change its description")
    public ApiResponse<ListView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(lists.update(id, r.version(), r.name(), r.description()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("audience.list.delete")
    @Operation(summary = "Delete a list (its contacts stay); it can be restored for 30 days")
    public void delete(@PathVariable UUID id) {
        lists.delete(id);
    }

    @PostMapping("/{id}/restore")
    @RequiresPermission("audience.list.delete")
    @Operation(summary = "Restore a deleted list with its contacts")
    public ApiResponse<ListView> restore(@PathVariable UUID id) {
        return ApiResponse.of(lists.restore(id));
    }

    @GetMapping("/{id}/activity")
    @RequiresPermission("audience.list.view")
    @Operation(summary = "What happened to a list, newest first; pass nextBefore as before for more")
    public ApiResponse<ActivityPage> activity(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.of(lists.activity(id, before, size));
    }

    public record ContactsRequest(@NotNull @Size(min = 1, max = ListService.MAX_CONTACTS) List<UUID> contactIds) {}

    @PostMapping("/{id}/contacts")
    @RequiresPermission("audience.list.update")
    @Operation(summary = "Put up to 1,000 contacts on a list; those already on it are left as they are")
    public ApiResponse<AddResult> add(@PathVariable UUID id, @Valid @RequestBody ContactsRequest r) {
        return ApiResponse.of(lists.addContacts(id, r.contactIds()));
    }

    @PostMapping("/{id}/contacts/remove")
    @RequiresPermission("audience.list.update")
    @Operation(summary = "Take up to 1,000 contacts off a list; the contacts themselves stay")
    public ApiResponse<RemoveResult> remove(@PathVariable UUID id, @Valid @RequestBody ContactsRequest r) {
        return ApiResponse.of(lists.removeContacts(id, r.contactIds()));
    }

    public record MoveRequest(
            @NotNull @Size(min = 1, max = ListService.MAX_CONTACTS) List<UUID> contactIds, @NotNull UUID toListId) {}

    @PostMapping("/{id}/contacts/move")
    @RequiresPermission("audience.list.update")
    @Operation(summary = "Move up to 1,000 contacts from this list to another")
    public ApiResponse<MoveResult> move(@PathVariable UUID id, @Valid @RequestBody MoveRequest r) {
        return ApiResponse.of(lists.moveContacts(id, r.contactIds(), r.toListId()));
    }
}
