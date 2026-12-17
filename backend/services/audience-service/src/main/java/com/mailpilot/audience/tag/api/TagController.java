package com.mailpilot.audience.tag.api;

import com.mailpilot.audience.tag.application.TagService;
import com.mailpilot.audience.tag.application.TagService.TagView;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Tags: free labels on contacts. */
@RestController
@RequestMapping("/api/v1/audience/tags")
@io.swagger.v3.oas.annotations.tags.Tag(name = "Tags", description = "Labels on contacts")
public class TagController {

    private final TagService tags;

    public TagController(TagService tags) {
        this.tags = tags;
    }

    @GetMapping
    @RequiresPermission({"audience.tag.view", "audience.contact.view"})
    @Operation(summary = "Every tag, with how many contacts have it")
    public ApiResponse<List<TagView>> list() {
        return ApiResponse.of(tags.list());
    }

    public record TagRequest(@NotBlank @Size(max = 50) String name, @Size(max = 20) String color) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.tag.create")
    @Operation(summary = "Add a tag")
    public ApiResponse<TagView> create(@Valid @RequestBody TagRequest r) {
        return ApiResponse.of(tags.create(r.name(), r.color()));
    }

    public record UpdateRequest(
            @NotNull @PositiveOrZero Long version, @NotBlank @Size(max = 50) String name, String color) {}

    @PutMapping("/{id}")
    @RequiresPermission("audience.tag.update")
    @Operation(summary = "Rename a tag or change its colour")
    public ApiResponse<TagView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(tags.update(id, r.version(), r.name(), r.color()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("audience.tag.delete")
    @Operation(summary = "Delete a tag; it comes off every contact")
    public void delete(@PathVariable UUID id) {
        tags.delete(id);
    }
}
