package com.mailpilot.content.template.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.content.template.application.CategoryService;
import com.mailpilot.content.template.application.TemplateViews.CategoryView;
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

/** Template categories (C-03): one flat list; anyone who may change templates manages it. */
@RestController
@RequestMapping("/api/v1/content/template-categories")
@Validated
@Tag(name = "Template categories", description = "A shared list to file templates in")
public class CategoryController {

    private final CategoryService categories;

    public CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    @RequiresPermission("design.template.view")
    @Operation(summary = "All categories by name, with how many templates you can see in each (at most 50)")
    public ApiResponse<List<CategoryView>> list() {
        return ApiResponse.of(categories.list());
    }

    public record CreateRequest(@Size(max = 100) String name) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("design.template.update")
    @Operation(summary = "Add a category")
    public ApiResponse<CategoryView> create(@Valid @RequestBody CreateRequest r) {
        return ApiResponse.of(categories.create(r.name()));
    }

    public record RenameRequest(@NotNull @PositiveOrZero Long version, @Size(max = 100) String name) {}

    @PutMapping("/{id}")
    @RequiresPermission("design.template.update")
    @Operation(summary = "Rename a category")
    public ApiResponse<CategoryView> rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest r) {
        return ApiResponse.of(categories.rename(id, r.version(), r.name()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("design.template.update")
    @Operation(summary = "Delete a category; its templates stay, without a category")
    public void delete(@PathVariable UUID id) {
        categories.delete(id);
    }
}
