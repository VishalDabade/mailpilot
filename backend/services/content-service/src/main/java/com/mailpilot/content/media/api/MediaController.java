package com.mailpilot.content.media.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.content.media.application.MediaService;
import com.mailpilot.content.media.application.MediaService.Upload;
import com.mailpilot.content.media.application.MediaViews.BulkResult;
import com.mailpilot.content.media.application.MediaViews.DeletedMedia;
import com.mailpilot.content.media.application.MediaViews.MediaView;
import com.mailpilot.content.media.application.MediaViews.UploadResult;
import com.mailpilot.content.media.application.MediaViews.Usage;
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
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The media library (C-01): images for emails, with public signed links. */
@RestController
@RequestMapping("/api/v1/content/media")
@Validated
@Tag(name = "Media library", description = "Images for emails")
public class MediaController {

    private final MediaService media;

    public MediaController(MediaService media) {
        this.media = media;
    }

    @GetMapping
    @RequiresPermission("design.media.view")
    @Operation(
            summary = "Images, newest first by default; q searches the name and alt text; filters"
                    + " type:eq:jpeg|png|gif|webp, folder:eq:<id>|none, pinned:eq:true|false (your own pins)")
    public ApiResponse<List<MediaView>> list(
            @QuerySpec(
                            sortable = {"createdAt", "name", "sizeBytes"},
                            filterable = {"type", "folder", "pinned"},
                            defaultSort = "createdAt,desc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(media.list(query));
    }

    @GetMapping("/usage")
    @RequiresPermission("design.media.view")
    @Operation(summary = "How many images there are and how much space their files take")
    public ApiResponse<Usage> usage() {
        return ApiResponse.of(media.usage());
    }

    @GetMapping("/deleted")
    @RequiresPermission("design.media.delete")
    @Operation(summary = "Deleted images that can still be restored, newest first")
    public ApiResponse<List<DeletedMedia>> deleted(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(media.deleted(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission("design.media.view")
    @Operation(summary = "One image")
    public ApiResponse<MediaView> get(@PathVariable UUID id) {
        return ApiResponse.of(media.get(id));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission("design.media.create")
    @Operation(summary = "Upload up to 20 images (JPG, PNG, GIF, WebP; 10 MB each); files that do not fit are listed")
    public ApiResponse<UploadResult> upload(
            @RequestPart("files") List<MultipartFile> files, @RequestParam(required = false) UUID folderId) {
        List<Upload> uploads = files.stream()
                .map(f -> new Upload(f.getOriginalFilename(), f.getSize(), f::getInputStream))
                .toList();
        return ApiResponse.of(media.upload(uploads, folderId));
    }

    public record UpdateRequest(
            @NotNull @PositiveOrZero Long version, @Size(max = 200) String name, @Size(max = 500) String altText) {}

    @PutMapping("/{id}")
    @RequiresPermission("design.media.update")
    @Operation(summary = "Rename an image or change its alt text")
    public ApiResponse<MediaView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(media.update(id, r.version(), r.name(), r.altText()));
    }

    public record ResizeRequest(@NotNull @Min(MediaService.MIN_WIDTH) @Max(10_000) Integer width) {}

    @PostMapping("/{id}/resize")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("design.media.create")
    @Operation(summary = "Make a narrower copy of an image, in proportion; the image itself stays")
    public ApiResponse<MediaView> resize(@PathVariable UUID id, @Valid @RequestBody ResizeRequest r) {
        return ApiResponse.of(media.resize(id, r.width()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("design.media.delete")
    @Operation(summary = "Delete an image; it still loads in sent emails and can be restored for 30 days")
    public void delete(@PathVariable UUID id) {
        media.delete(id);
    }

    /** The chosen images, at most 100. */
    public record IdsRequest(@NotNull @Size(min = 1, max = MediaService.MAX_BULK) List<UUID> ids) {}

    public record MoveRequest(@NotNull @Size(min = 1, max = MediaService.MAX_BULK) List<UUID> ids, UUID folderId) {}

    public record PinRequest(@NotNull @Size(min = 1, max = MediaService.MAX_BULK) List<UUID> ids, boolean pinned) {}

    @PostMapping("/move")
    @RequiresPermission("design.media.update")
    @Operation(summary = "Put images in a folder (folderId null: in none); their links stay the same")
    public ApiResponse<BulkResult> move(@Valid @RequestBody MoveRequest r) {
        return ApiResponse.of(media.move(r.ids(), r.folderId()));
    }

    @PostMapping("/pin")
    @RequiresPermission("design.media.view")
    @Operation(summary = "Pin or unpin images, for yourself only (at most 100 pinned)")
    public ApiResponse<BulkResult> pin(@Valid @RequestBody PinRequest r) {
        return ApiResponse.of(media.pin(r.ids(), r.pinned()));
    }

    @PostMapping("/delete")
    @RequiresPermission("design.media.delete")
    @Operation(summary = "Delete several images; each can be restored for 30 days")
    public ApiResponse<BulkResult> deleteAll(@Valid @RequestBody IdsRequest r) {
        return ApiResponse.of(media.deleteAll(r.ids()));
    }

    @PostMapping("/{id}/restore")
    @RequiresPermission("design.media.delete")
    @Operation(summary = "Restore a deleted image")
    public ApiResponse<MediaView> restore(@PathVariable UUID id) {
        return ApiResponse.of(media.restore(id));
    }
}
