package com.mailpilot.content.media.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;

/**
 * An image in the media library. The file never changes: a resized copy is a new image. Deleted images
 * are kept (and still load in sent emails) for a while, then removed with their files.
 */
@Entity
@Table(name = "media_asset")
@SoftDeletable
@SQLRestriction("deleted_at is null")
public class MediaAsset extends AuditedEntity {

    /** What was measured and stored for a new image. */
    public record Stored(
            String contentType,
            String fileKey,
            String thumbKey,
            long sizeBytes,
            int width,
            int height,
            boolean animated,
            String sha256) {}

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "alt_text", length = 500)
    private String altText;

    @NotAudited
    @Column(name = "content_type", nullable = false, length = 20)
    private String contentType;

    @NotAudited
    @Column(name = "file_key", nullable = false, length = 120)
    private String fileKey;

    @NotAudited
    @Column(name = "thumb_key", length = 120)
    private String thumbKey;

    @NotAudited
    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @NotAudited
    @Column(nullable = false)
    private int width;

    @NotAudited
    @Column(nullable = false)
    private int height;

    @NotAudited
    @Column(nullable = false)
    private boolean animated;

    @NotAudited
    @Column(nullable = false, length = 64)
    private String sha256;

    @NotAudited
    @Column(name = "resized_from")
    private UUID resizedFrom;

    @Column(name = "folder_id")
    private UUID folderId;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    protected MediaAsset() {}

    public static MediaAsset create(
            String name, String altText, Stored s, UUID resizedFrom, UUID folderId, String ownerName) {
        MediaAsset m = new MediaAsset();
        m.folderId = folderId;
        m.name = name;
        m.altText = altText;
        m.contentType = s.contentType();
        m.fileKey = s.fileKey();
        m.thumbKey = s.thumbKey();
        m.sizeBytes = s.sizeBytes();
        m.width = s.width();
        m.height = s.height();
        m.animated = s.animated();
        m.sha256 = s.sha256();
        m.resizedFrom = resizedFrom;
        m.ownerName = ownerName;
        return m;
    }

    /** @return the names of the attributes that changed */
    public List<String> update(String newName, String newAltText) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(name, newName)) {
            changed.add("name");
        }
        if (!Objects.equals(altText, newAltText)) {
            changed.add("altText");
        }
        name = newName;
        altText = newAltText;
        return changed;
    }

    /** @return whether the folder changed */
    public boolean moveTo(UUID newFolderId) {
        boolean changed = !Objects.equals(folderId, newFolderId);
        folderId = newFolderId;
        return changed;
    }

    public UUID getFolderId() {
        return folderId;
    }

    public String getName() {
        return name;
    }

    public String getAltText() {
        return altText;
    }

    public String getContentType() {
        return contentType;
    }

    public String getFileKey() {
        return fileKey;
    }

    public String getThumbKey() {
        return thumbKey;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public boolean isAnimated() {
        return animated;
    }

    public String getSha256() {
        return sha256;
    }

    public UUID getResizedFrom() {
        return resizedFrom;
    }

    public String getOwnerName() {
        return ownerName;
    }
}
