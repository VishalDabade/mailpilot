package com.mailpilot.content.media.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, UUID>, JpaSpecificationExecutor<MediaAsset> {

    /** Live or deleted (normal queries hide deleted ones): public links keep working until the purge. */
    @Query(value = "select * from media_asset where id = :id", nativeQuery = true)
    Optional<MediaAsset> findAnyById(@Param("id") UUID id);

    @Query(value = "select * from media_asset where id = :id and deleted_at is not null", nativeQuery = true)
    Optional<MediaAsset> findDeleted(@Param("id") UUID id);

    /** Deleted images, of {@code owner} only when not null (OWN scope). */
    @Query(
            value = "select * from media_asset where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = :owner) order by deleted_at desc, id desc",
            countQuery = "select count(*) from media_asset where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = :owner)",
            nativeQuery = true)
    Page<MediaAsset> findAllDeleted(@Param("owner") UUID owner, Pageable page);

    /** Live images and the bytes they take, originals only; of {@code owner} only when not null (OWN scope). */
    @Query(
            value = "select count(*) as images, coalesce(sum(size_bytes), 0) as bytes from media_asset"
                    + " where deleted_at is null and (cast(:owner as uuid) is null or created_by = :owner)",
            nativeQuery = true)
    Usage usage(@Param("owner") UUID owner);

    interface Usage {
        long getImages();

        long getBytes();
    }

    @Query(value = "select asset_id from media_asset_pin where user_id = :userId", nativeQuery = true)
    List<UUID> pinnedBy(@Param("userId") UUID userId);

    @Modifying
    @Query(
            value = "insert into media_asset_pin (user_id, asset_id, pinned_at)"
                    + " select :userId, id, :at from media_asset where id in (:ids) and deleted_at is null"
                    + " on conflict do nothing",
            nativeQuery = true)
    int pin(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids, @Param("at") Instant at);

    @Modifying
    @Query(value = "delete from media_asset_pin where user_id = :userId and asset_id in (:ids)", nativeQuery = true)
    int unpin(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids);

    @Query(
            value = "select * from media_asset where deleted_at is not null and deleted_at < :cutoff limit 200",
            nativeQuery = true)
    List<MediaAsset> findDeletedBefore(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query(value = "delete from media_asset where id in (:ids) and deleted_at is not null", nativeQuery = true)
    int purge(@Param("ids") List<UUID> ids);
}
