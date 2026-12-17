package com.mailpilot.content.media.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MediaFolderRepository extends JpaRepository<MediaFolder, UUID> {

    List<MediaFolder> findAllByOrderByNameAsc();

    List<MediaFolder> findByParentIdIsNull();

    List<MediaFolder> findByParentId(UUID parentId);

    /** The folders directly inside {@code parentId}; at the top for null. */
    default List<MediaFolder> findChildren(UUID parentId) {
        return parentId == null ? findByParentIdIsNull() : findByParentId(parentId);
    }

    /** Live images directly in each folder. */
    @Query(
            value = "select folder_id as folderId, count(*) as images from media_asset"
                    + " where deleted_at is null and folder_id is not null group by folder_id",
            nativeQuery = true)
    List<FolderCount> imageCounts();

    interface FolderCount {
        UUID getFolderId();

        long getImages();
    }

    @Query(
            value = "select count(*) from media_asset where deleted_at is null and folder_id is null",
            nativeQuery = true)
    long countUnfiled();

    /** Images, deleted ones included, moved to another folder (null: none). */
    @Modifying
    @Query(value = "update media_asset set folder_id = :to where folder_id = :from", nativeQuery = true)
    int moveAllImages(@Param("from") UUID from, @Param("to") UUID to);

    @Query(value = "select folder_id from media_folder_pin where user_id = :userId", nativeQuery = true)
    List<UUID> pinnedBy(@Param("userId") UUID userId);

    @Modifying
    @Query(
            value = "insert into media_folder_pin (user_id, folder_id, pinned_at) values (:userId, :folderId, :at)"
                    + " on conflict do nothing",
            nativeQuery = true)
    int pin(@Param("userId") UUID userId, @Param("folderId") UUID folderId, @Param("at") Instant at);

    @Modifying
    @Query(
            value = "delete from media_folder_pin where user_id = :userId and folder_id in (:folderIds)",
            nativeQuery = true)
    int unpin(@Param("userId") UUID userId, @Param("folderIds") Collection<UUID> folderIds);
}
