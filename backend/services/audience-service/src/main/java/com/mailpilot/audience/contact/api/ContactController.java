package com.mailpilot.audience.contact.api;

import com.mailpilot.audience.activity.application.ActivityLog.ActivityPage;
import com.mailpilot.audience.contact.application.ContactService;
import com.mailpilot.audience.contact.application.ContactViews.ContactInput;
import com.mailpilot.audience.contact.application.ContactViews.ContactRow;
import com.mailpilot.audience.contact.application.ContactViews.ContactView;
import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.contact.application.ContactViews.DeletedContact;
import com.mailpilot.audience.contact.application.ContactViews.FilterOptions;
import com.mailpilot.audience.contact.application.ContactViews.RestoreResult;
import com.mailpilot.audience.contact.application.ContactViews.StatusChangeView;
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
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

/** Contacts (module.md 4): list, look up, add, change, tag, change status, delete and restore. */
@RestController
@RequestMapping("/api/v1/audience/contacts")
@Validated
@Tag(name = "Contacts", description = "The people you send email to")
public class ContactController {

    private final ContactService contacts;

    public ContactController(ContactService contacts) {
        this.contacts = contacts;
    }

    @GetMapping
    @RequiresPermission("audience.contact.view")
    @Operation(
            summary = "Contacts, page by page",
            description =
                    "Filters: status, source, country, tagId, listId, groupId, ownerId (eq, in); createdAt, updatedAt (ranges)."
                            + " Custom fields: cf=key:op:value with eq, ne, like (text), gt, gte, lt, lte (number, date),"
                            + " null. q searches email, name and company.")
    public ApiResponse<List<ContactRow>> list(
            @QuerySpec(
                            sortable = {
                                "email",
                                "firstName",
                                "lastName",
                                "company",
                                "jobTitle",
                                "country",
                                "state",
                                "city",
                                "status",
                                "createdAt",
                                "updatedAt"
                            },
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
                            defaultSort = "createdAt,desc",
                            searchable = true)
                    PageQuery query,
            @RequestParam(name = "cf", required = false) List<String> custom) {
        return ApiResponse.page(contacts.list(query, CustomFilter.parse(custom)));
    }

    @GetMapping("/filters")
    @RequiresPermission("audience.contact.view")
    @Operation(summary = "What the list's filters offer: statuses, countries in use, owners and tags")
    public ApiResponse<FilterOptions> filters() {
        return ApiResponse.of(contacts.filterOptions());
    }

    @GetMapping("/deleted")
    @RequiresPermission("audience.contact.delete")
    @Operation(summary = "Deleted contacts that can still be restored, newest first")
    public ApiResponse<List<DeletedContact>> deleted(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(contacts.deleted(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission("audience.contact.view")
    @Operation(summary = "One contact, with tags and custom values")
    public ApiResponse<ContactView> get(@PathVariable UUID id) {
        return ApiResponse.of(contacts.get(id));
    }

    public record ContactRequest(
            @Size(max = 254) String email,
            @Size(max = 100) String firstName,
            @Size(max = 100) String lastName,
            @Size(max = 40) String phone,
            @Size(max = 200) String company,
            @Size(max = 100) String jobTitle,
            @Size(max = 2) String country,
            @Size(max = 100) String state,
            @Size(max = 100) String city,
            LocalDate dateOfBirth,
            Map<String, Object> custom) {

        ContactInput input() {
            return new ContactInput(
                    email, firstName, lastName, phone, company, jobTitle, country, state, city, dateOfBirth, custom);
        }
    }

    public record NewContactRequest(
            @NotNull @Valid ContactRequest contact,
            String status,
            boolean consent,
            @Size(max = 50) List<UUID> tagIds) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.contact.create")
    @Operation(summary = "Add a contact; subscribed needs confirmation that they agreed to receive email")
    public ApiResponse<ContactView> create(@Valid @RequestBody NewContactRequest r) {
        return ApiResponse.of(contacts.create(r.contact().input(), r.status(), r.consent(), r.tagIds()));
    }

    public record UpdateRequest(@NotNull @PositiveOrZero Long version, @NotNull @Valid ContactRequest contact) {}

    @PutMapping("/{id}")
    @RequiresPermission("audience.contact.update")
    @Operation(summary = "Change a contact's attributes and custom values")
    public ApiResponse<ContactView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(contacts.update(id, r.version(), r.contact().input()));
    }

    public record StatusRequest(@NotBlank String status, @NotBlank @Size(max = 500) String reason, boolean consent) {}

    @PostMapping("/{id}/status")
    @RequiresPermission("audience.contact.update")
    @Operation(summary = "Subscribe or unsubscribe a contact by hand, with a reason")
    public ApiResponse<ContactView> status(@PathVariable UUID id, @Valid @RequestBody StatusRequest r) {
        return ApiResponse.of(contacts.changeStatus(id, r.status(), r.reason(), r.consent()));
    }

    public record TagsRequest(@NotNull @Size(max = 50) List<UUID> tagIds) {}

    @PutMapping("/{id}/tags")
    @RequiresPermission("audience.contact.update")
    @Operation(summary = "Give a contact exactly these tags")
    public ApiResponse<ContactView> tags(@PathVariable UUID id, @Valid @RequestBody TagsRequest r) {
        return ApiResponse.of(contacts.setTags(id, r.tagIds()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("audience.contact.delete")
    @Operation(summary = "Delete a contact; it can be restored for 30 days")
    public void delete(@PathVariable UUID id) {
        contacts.delete(id);
    }

    public record RestoreRequest(@NotNull @Size(max = 1000) List<UUID> contactIds) {}

    @PostMapping("/deleted/restore")
    @RequiresPermission("audience.contact.delete")
    @Operation(summary = "Restore up to 1,000 deleted contacts")
    public ApiResponse<RestoreResult> restoreMany(@Valid @RequestBody RestoreRequest r) {
        return ApiResponse.of(contacts.restoreMany(r.contactIds()));
    }

    @PostMapping("/{id}/restore")
    @RequiresPermission("audience.contact.delete")
    @Operation(summary = "Restore a deleted contact")
    public ApiResponse<ContactView> restore(@PathVariable UUID id) {
        return ApiResponse.of(contacts.restore(id));
    }

    @GetMapping("/{id}/status-history")
    @RequiresPermission("audience.contact.view")
    @Operation(summary = "Every status change of a contact, newest first")
    public ApiResponse<List<StatusChangeView>> statusHistory(@PathVariable UUID id) {
        return ApiResponse.of(contacts.statusHistory(id));
    }

    @GetMapping("/{id}/activity")
    @RequiresPermission("audience.contact.view")
    @Operation(summary = "What happened to a contact, newest first; pass nextBefore as before for more")
    public ApiResponse<ActivityPage> activity(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.of(contacts.activity(id, before, size));
    }
}
