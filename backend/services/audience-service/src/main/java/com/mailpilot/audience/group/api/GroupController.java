package com.mailpilot.audience.group.api;

import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.group.application.GroupService;
import com.mailpilot.audience.group.application.GroupViews.AddResult;
import com.mailpilot.audience.group.application.GroupViews.DeletedGroup;
import com.mailpilot.audience.group.application.GroupViews.GroupInput;
import com.mailpilot.audience.group.application.GroupViews.GroupOption;
import com.mailpilot.audience.group.application.GroupViews.GroupRow;
import com.mailpilot.audience.group.application.GroupViews.GroupView;
import com.mailpilot.audience.group.application.GroupViews.MoveResult;
import com.mailpilot.audience.group.application.GroupViews.RemoveResult;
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
 * Groups (module.md 6): create, change, duplicate, delete and restore groups, and add (chosen contacts or
 * whole lists), remove or move their contacts. A group's contacts are read from the contact list with the
 * filter {@code groupId:eq:<id>}.
 */
@RestController
@RequestMapping("/api/v1/audience/groups")
@Validated
@Tag(name = "Groups", description = "Groups of contacts with a category, colour and status")
public class GroupController {

    private final GroupService groups;

    public GroupController(GroupService groups) {
        this.groups = groups;
    }

    @GetMapping
    @RequiresPermission("audience.group.view")
    @Operation(
            summary = "Groups, page by page, with how many contacts each has",
            description = "Filters: status, category, ownerId (eq, in). q searches the name.")
    public ApiResponse<List<GroupRow>> list(
            @QuerySpec(
                            sortable = {"name", "category", "createdAt", "updatedAt"},
                            filterable = {"status", "category", "ownerId"},
                            defaultSort = "name,asc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(groups.list(query));
    }

    @GetMapping("/all")
    @RequiresPermission("audience.group.view")
    @Operation(summary = "Every group by name, for pickers; editable=true keeps only groups the caller may change")
    public ApiResponse<List<GroupOption>> all(@RequestParam(defaultValue = "false") boolean editable) {
        return ApiResponse.of(groups.options(editable));
    }

    @GetMapping("/categories")
    @RequiresPermission("audience.group.view")
    @Operation(summary = "The categories in use, to suggest while typing one")
    public ApiResponse<List<String>> categories() {
        return ApiResponse.of(groups.categories());
    }

    @GetMapping("/deleted")
    @RequiresPermission("audience.group.delete")
    @Operation(summary = "Deleted groups that can still be restored, newest first")
    public ApiResponse<List<DeletedGroup>> deleted(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(groups.deleted(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission("audience.group.view")
    @Operation(summary = "One group, with how many contacts it has")
    public ApiResponse<GroupView> get(@PathVariable UUID id) {
        return ApiResponse.of(groups.get(id));
    }

    public record GroupRequest(
            @Size(max = 100) String name,
            @Size(max = 500) String description,
            @Size(max = 60) String category,
            @Size(max = 20) String color,
            @Size(max = 10) String status) {

        GroupInput input() {
            return new GroupInput(name, description, category, color, status);
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.group.create")
    @Operation(summary = "Create a group; names are unique, case ignored")
    public ApiResponse<GroupView> create(@Valid @RequestBody GroupRequest r) {
        return ApiResponse.of(groups.create(r.input()));
    }

    public record UpdateRequest(@NotNull @PositiveOrZero Long version, @NotNull @Valid GroupRequest group) {}

    @PutMapping("/{id}")
    @RequiresPermission("audience.group.update")
    @Operation(summary = "Change a group's name, description, category, colour or status")
    public ApiResponse<GroupView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(groups.update(id, r.version(), r.group().input()));
    }

    public record DuplicateRequest(@Size(max = 100) String name) {}

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.group.create")
    @Operation(summary = "A new group with the same settings and contacts, under a new name")
    public ApiResponse<GroupView> duplicate(@PathVariable UUID id, @Valid @RequestBody DuplicateRequest r) {
        return ApiResponse.of(groups.duplicate(id, r.name()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("audience.group.delete")
    @Operation(summary = "Delete a group (its contacts stay); it can be restored for 30 days")
    public void delete(@PathVariable UUID id) {
        groups.delete(id);
    }

    @PostMapping("/{id}/restore")
    @RequiresPermission("audience.group.delete")
    @Operation(summary = "Restore a deleted group with its contacts")
    public ApiResponse<GroupView> restore(@PathVariable UUID id) {
        return ApiResponse.of(groups.restore(id));
    }

    @GetMapping("/{id}/activity")
    @RequiresPermission("audience.group.view")
    @Operation(summary = "What happened to a group, newest first; pass nextBefore as before for more")
    public ApiResponse<ActivityPage> activity(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.of(groups.activity(id, before, size));
    }

    public record ContactsRequest(@NotNull @Size(min = 1, max = GroupService.MAX_CONTACTS) List<UUID> contactIds) {}

    @PostMapping("/{id}/contacts")
    @RequiresPermission("audience.group.update")
    @Operation(summary = "Put up to 1,000 contacts in a group; those already in it are left as they are")
    public ApiResponse<AddResult> add(@PathVariable UUID id, @Valid @RequestBody ContactsRequest r) {
        return ApiResponse.of(groups.addContacts(id, r.contactIds()));
    }

    public record ListsRequest(@NotNull @Size(min = 1, max = 50) List<UUID> listIds) {}

    @PostMapping("/{id}/contacts/from-lists")
    @RequiresPermission("audience.group.update")
    @Operation(summary = "Put every contact of up to 50 lists in a group (at most 100,000 contacts)")
    public ApiResponse<AddResult> addFromLists(@PathVariable UUID id, @Valid @RequestBody ListsRequest r) {
        return ApiResponse.of(groups.addFromLists(id, r.listIds()));
    }

    @PostMapping("/{id}/contacts/remove")
    @RequiresPermission("audience.group.update")
    @Operation(summary = "Take up to 1,000 contacts out of a group; the contacts themselves stay")
    public ApiResponse<RemoveResult> remove(@PathVariable UUID id, @Valid @RequestBody ContactsRequest r) {
        return ApiResponse.of(groups.removeContacts(id, r.contactIds()));
    }

    public record MoveRequest(
            @NotNull @Size(min = 1, max = GroupService.MAX_CONTACTS) List<UUID> contactIds, @NotNull UUID toGroupId) {}

    @PostMapping("/{id}/contacts/move")
    @RequiresPermission("audience.group.update")
    @Operation(summary = "Move up to 1,000 contacts from this group to another")
    public ApiResponse<MoveResult> move(@PathVariable UUID id, @Valid @RequestBody MoveRequest r) {
        return ApiResponse.of(groups.moveContacts(id, r.contactIds(), r.toGroupId()));
    }
}
