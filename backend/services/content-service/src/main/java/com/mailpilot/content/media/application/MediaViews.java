package com.mailpilot.content.media.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the media APIs return (never entities). */
public final class MediaViews {

    private MediaViews() {}

    /**
     * One image.
     *
     * @param url the public, signed link emails load the image from
     * @param thumbUrl a small preview; the image itself for WebP
     * @param resizable whether a smaller copy can be made (JPG, PNG and still GIF)
     * @param folderId the folder it is in; null when in none
     * @param pinned whether the person asking pinned it
     */
    public record MediaView(
            UUID id,
            String name,
            String altText,
            String contentType,
            long sizeBytes,
            int width,
            int height,
            boolean animated,
            boolean resizable,
            String url,
            String thumbUrl,
            UUID resizedFrom,
            UUID folderId,
            boolean pinned,
            UUID ownerId,
            String ownerName,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    /** A file that was not taken, and why. */
    public record Rejected(String fileName, String code, String message) {}

    public record UploadResult(List<MediaView> uploaded, List<Rejected> rejected) {}

    public record DeletedMedia(UUID id, String name, String thumbUrl, Instant deletedAt, Instant removedForGoodAt) {}

    /** Live images and the bytes their files take (thumbnails not counted). */
    public record Usage(long images, long bytes) {}

    /**
     * A folder.
     *
     * @param depth 1 at the top, at most 3
     * @param images live images directly in it (not in folders inside it)
     * @param pinned whether the person asking pinned it
     */
    public record FolderView(
            UUID id, String name, UUID parentId, int depth, long images, boolean pinned, long version) {}

    /** Every folder, and how many images are in none. */
    public record FolderTree(List<FolderView> folders, long unfiled) {}

    /** What moved up a level when a folder was deleted. */
    public record FolderDeleted(int images, int folders) {}

    /** How many of the chosen images were changed; the others were already so, or are gone. */
    public record BulkResult(int changed) {}

    /** A file to send to a browser or email program. */
    public record PublicFile(String contentType, String etag, java.io.InputStream content) {}
}
