package com.mailpilot.content.template.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.content.template.application.SectionService;
import com.mailpilot.content.template.application.SectionService.SectionView;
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

/** Reusable sections (C-02): email rows saved to add to other emails. Uses the template permissions. */
@RestController
@RequestMapping("/api/v1/content/sections")
@Validated
@Tag(name = "Email sections", description = "Rows saved to reuse in other emails")
public class SectionController {

    private final SectionService sections;

    public SectionController(SectionService sections) {
        this.sections = sections;
    }

    @GetMapping
    @RequiresPermission("design.template.view")
    @Operation(summary = "All saved sections, by name (at most 200)")
    public ApiResponse<List<SectionView>> list() {
        return ApiResponse.of(sections.list());
    }

    public record CreateRequest(
            @Size(max = 200) String name, @NotNull @Size(max = SectionService.MAX_MJML_BYTES) String mjml) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("design.template.create")
    @Operation(summary = "Save one row (an mj-section) as a section")
    public ApiResponse<SectionView> create(@Valid @RequestBody CreateRequest r) {
        return ApiResponse.of(sections.create(r.name(), r.mjml()));
    }

    public record RenameRequest(@NotNull @PositiveOrZero Long version, @Size(max = 200) String name) {}

    @PutMapping("/{id}")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Rename a section")
    public ApiResponse<SectionView> rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest r) {
        return ApiResponse.of(sections.rename(id, r.version(), r.name()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("design.template.delete")
    @Operation(summary = "Delete a section for good; emails that use it keep their copy")
    public void delete(@PathVariable UUID id) {
        sections.delete(id);
    }
}
