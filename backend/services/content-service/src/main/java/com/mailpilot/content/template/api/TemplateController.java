package com.mailpilot.content.template.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.content.template.application.TemplateService;
import com.mailpilot.content.template.application.TemplateViews.RevisionView;
import com.mailpilot.content.template.application.TemplateViews.Saved;
import com.mailpilot.content.template.application.TemplateViews.TemplateDetail;
import com.mailpilot.content.template.application.TemplateViews.TemplateSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Email templates (C-02): made in the drag-and-drop builder or as own HTML. */
@RestController
@RequestMapping("/api/v1/content/templates")
@Validated
@Tag(name = "Email templates", description = "Saved email designs")
public class TemplateController {

    private final TemplateService templates;

    public TemplateController(TemplateService templates) {
        this.templates = templates;
    }

    @GetMapping
    @RequiresPermission("design.template.view")
    @Operation(
            summary = "Templates you can see, starred first, then last changed by default; q searches the name;"
                    + " filters editor:eq:BUILDER|CODE, category:eq:<id>|none, scope:eq:all|mine|shared|favorites")
    public ApiResponse<List<TemplateSummary>> list(
            @QuerySpec(
                            sortable = {"updatedAt", "createdAt", "name"},
                            filterable = {"editor", "category", "scope"},
                            defaultSort = "updatedAt,desc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(templates.list(query));
    }

    @GetMapping("/{id}")
    @RequiresPermission("design.template.view")
    @Operation(summary = "A template with its content")
    public ApiResponse<TemplateDetail> get(@PathVariable UUID id) {
        return ApiResponse.of(templates.get(id));
    }

    /**
     * {@code html}: for code templates (pasted or imported), or the HTML of {@code mjml}, a starter design for
     * the builder to open; at most 1 MB. {@code categoryId}: the category to file it in. {@code campaignId}:
     * the email belongs to that campaign (D-03) and stays out of the template list.
     */
    public record CreateRequest(
            @Size(max = 200) String name,
            @NotNull String editor,
            @Size(max = TemplateService.MAX_HTML_BYTES) String html,
            @Size(max = TemplateService.MAX_PROJECT_CHARS) String mjml,
            UUID categoryId,
            UUID campaignId) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("design.template.create")
    @Operation(summary = "Create a template in the builder (BUILDER) or from own HTML (CODE)")
    public ApiResponse<TemplateDetail> create(@Valid @RequestBody CreateRequest r) {
        return ApiResponse.of(
                templates.create(r.name(), r.editor(), r.html(), r.mjml(), r.categoryId(), r.campaignId()));
    }

    public record RenameRequest(@NotNull @PositiveOrZero Long version, @Size(max = 200) String name) {}

    @PutMapping("/{id}")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Rename a template")
    public ApiResponse<TemplateSummary> rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest r) {
        return ApiResponse.of(templates.rename(id, r.version(), r.name()));
    }

    /** {@code categoryId} null takes the template out of its category. */
    public record CategoryRequest(UUID categoryId) {}

    @PutMapping("/{id}/category")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Move a template to a category, or out of its category (leaves its version alone)")
    public ApiResponse<TemplateSummary> category(@PathVariable UUID id, @RequestBody CategoryRequest r) {
        return ApiResponse.of(templates.file(id, r.categoryId()));
    }

    public record SharingRequest(@NotNull Boolean shared) {}

    @PutMapping("/{id}/sharing")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Share with the team, or keep to yourself; only the maker or a Super Admin may change it")
    public ApiResponse<TemplateSummary> sharing(@PathVariable UUID id, @Valid @RequestBody SharingRequest r) {
        return ApiResponse.of(templates.share(id, r.shared()));
    }

    @PutMapping("/{id}/favorite")
    @RequiresPermission("design.template.view")
    @Operation(summary = "Star a template (for you only)")
    public ApiResponse<TemplateSummary> favorite(@PathVariable UUID id) {
        return ApiResponse.of(templates.favorite(id, true));
    }

    @DeleteMapping("/{id}/favorite")
    @RequiresPermission("design.template.view")
    @Operation(summary = "Remove your star")
    public ApiResponse<TemplateSummary> unfavorite(@PathVariable UUID id) {
        return ApiResponse.of(templates.favorite(id, false));
    }

    /**
     * What the editor has now. {@code checkpoint}: the person pressed Save, so an earlier version is kept.
     */
    public record ContentRequest(
            @NotNull @PositiveOrZero Long version,
            @Size(max = TemplateService.MAX_PROJECT_CHARS) String project,
            @Size(max = TemplateService.MAX_PROJECT_CHARS) String mjml,
            @NotNull @Size(max = TemplateService.MAX_HTML_BYTES) String html,
            boolean checkpoint) {}

    @PutMapping("/{id}/content")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Save a template's content (the editor does this on its own while people work)")
    public ApiResponse<Saved> save(@PathVariable UUID id, @Valid @RequestBody ContentRequest r) {
        return ApiResponse.of(templates.save(id, r.version(), r.project(), r.mjml(), r.html(), r.checkpoint()));
    }

    /**
     * {@code campaignId}: the copy becomes that campaign's email (kept out of the template list); without it
     * the copy is a template. {@code name}: the copy's name, or "Copy of …".
     */
    public record CopyRequest(UUID campaignId, @Size(max = 200) String name) {}

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("design.template.create")
    @Operation(summary = "Copy a template, into a campaign or as a template")
    public ApiResponse<TemplateDetail> copy(
            @PathVariable UUID id, @Valid @RequestBody(required = false) CopyRequest r) {
        return ApiResponse.of(templates.copy(id, r == null ? null : r.campaignId(), r == null ? null : r.name()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("design.template.delete")
    @Operation(summary = "Delete a template for good")
    public void delete(@PathVariable UUID id) {
        templates.delete(id);
    }

    @GetMapping("/{id}/revisions")
    @RequiresPermission("design.template.view")
    @Operation(summary = "Earlier versions, newest first (at most 30)")
    public ApiResponse<List<RevisionView>> revisions(@PathVariable UUID id) {
        return ApiResponse.of(templates.revisions(id));
    }

    public record HtmlView(String html) {}

    @GetMapping("/{id}/html")
    @RequiresPermission("design.template.view")
    @Operation(summary = "Only the HTML of a template, for previews and thumbnails")
    public ApiResponse<HtmlView> html(@PathVariable UUID id) {
        return ApiResponse.of(new HtmlView(templates.html(id)));
    }

    @GetMapping("/{id}/revisions/{revisionId}")
    @RequiresPermission("design.template.view")
    @Operation(summary = "The HTML of an earlier version, to preview it")
    public ApiResponse<HtmlView> revision(@PathVariable UUID id, @PathVariable UUID revisionId) {
        return ApiResponse.of(new HtmlView(templates.revisionHtml(id, revisionId)));
    }

    public record RestoreRequest(@NotNull @PositiveOrZero Long version) {}

    @PostMapping("/{id}/revisions/{revisionId}/restore")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Put an earlier version back; the current content is kept as a version first")
    public ApiResponse<TemplateDetail> restore(
            @PathVariable UUID id, @PathVariable UUID revisionId, @Valid @RequestBody RestoreRequest r) {
        return ApiResponse.of(templates.restore(id, revisionId, r.version()));
    }
}
