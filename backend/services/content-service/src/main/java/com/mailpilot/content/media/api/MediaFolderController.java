package com.mailpilot.content.media.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.content.media.application.MediaFolderService;
import com.mailpilot.content.media.application.MediaViews.FolderDeleted;
import com.mailpilot.content.media.application.MediaViews.FolderTree;
import com.mailpilot.content.media.application.MediaViews.FolderView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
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

/** Folders of the media library (C-01 part 2), and the folders each person pins. */
@RestController
@RequestMapping("/api/v1/content/media/folders")
@Validated
@Tag(name = "Media folders", description = "Folders for images")
public class MediaFolderController {

    private final MediaFolderService folders;

    public MediaFolderController(MediaFolderService folders) {
        this.folders = folders;
    }

    @GetMapping
    @RequiresPermission("design.media.view")
    @Operation(summary = "Every folder by name, with depth, image count and whether you pinned it")
    public ApiResponse<FolderTree> tree() {
        return ApiResponse.of(folders.tree());
    }

    public record CreateRequest(@Size(max = 100) String name, UUID parentId) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("design.media.create")
    @Operation(summary = "Create a folder, at the top or inside another (at most 3 levels)")
    public ApiResponse<FolderView> create(@Valid @RequestBody CreateRequest r) {
        return ApiResponse.of(folders.create(r.name(), r.parentId()));
    }

    public record RenameRequest(@NotNull @PositiveOrZero Long version, @Size(max = 100) String name) {}

    @PutMapping("/{id}")
    @RequiresPermission("design.media.update")
    @Operation(summary = "Rename a folder")
    public ApiResponse<FolderView> rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest r) {
        return ApiResponse.of(folders.rename(id, r.version(), r.name()));
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("design.media.delete")
    @Operation(summary = "Delete a folder; its images and folders move up a level, no image is deleted")
    public ApiResponse<FolderDeleted> delete(@PathVariable UUID id) {
        return ApiResponse.of(folders.delete(id));
    }

    @PutMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("design.media.view")
    @Operation(summary = "Pin a folder, for yourself only (at most 20)")
    public void pin(@PathVariable UUID id) {
        folders.pin(id);
    }

    @DeleteMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("design.media.view")
    @Operation(summary = "Unpin a folder")
    public void unpin(@PathVariable UUID id) {
        folders.unpin(id);
    }
}
