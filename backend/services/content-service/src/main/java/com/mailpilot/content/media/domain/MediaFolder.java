package com.mailpilot.content.media.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * A folder in the media library, up to three levels deep. Deleting one moves its images and folders up a
 * level; it is then removed for good.
 */
@Entity
@Table(name = "media_folder")
public class MediaFolder extends AuditedEntity {

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "parent_id")
    private UUID parentId;

    protected MediaFolder() {}

    public static MediaFolder create(String name, UUID parentId) {
        MediaFolder f = new MediaFolder();
        f.name = name;
        f.parentId = parentId;
        return f;
    }

    public void rename(String newName) {
        name = newName;
    }

    /** Puts the folder under another one (or at the top), with a name that is free there. */
    public void moveTo(UUID newParentId, String newName) {
        parentId = newParentId;
        name = newName;
    }

    public String getName() {
        return name;
    }

    public UUID getParentId() {
        return parentId;
    }
}
