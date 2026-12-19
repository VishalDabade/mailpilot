package com.mailpilot.audience.group.domain;

import java.time.Instant;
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

public interface ContactGroupRepository
        extends JpaRepository<ContactGroup, UUID>, JpaSpecificationExecutor<ContactGroup> {

    /** A group of {@code owner} with this name: names are unique per person (user-level isolation). */
    @Query("select g from ContactGroup g where lower(g.name) = lower(:name) and g.createdBy = :owner")
    Optional<ContactGroup> findByName(@Param("name") String name, @Param("owner") UUID owner);

    /** Live groups by name, for pickers; {@code owner} limits them to one creator. */
    @Query("select g from ContactGroup g where (:owner is null or g.createdBy = :owner) order by lower(g.name)")
    List<ContactGroup> findAllByName(@Param("owner") UUID owner);

    /** Categories in use, each spelt as most recently used. */
    @Query(
            value = "select distinct on (lower(category)) category from contact_group"
                    + " where deleted_at is null and category is not null order by lower(category), updated_at desc",
            nativeQuery = true)
    List<String> categories();

    /** The spelling of a category already in use, if any (so "news" joins "News"). */
    @Query(
            value = "select category from contact_group where deleted_at is null and lower(category) = lower(:c)"
                    + " order by updated_at desc limit 1",
            nativeQuery = true)
    Optional<String> categorySpelling(@Param("c") String category);

    @Query(value = "select * from contact_group where id = :id and deleted_at is not null", nativeQuery = true)
    Optional<ContactGroup> findDeleted(@Param("id") UUID id);

    @Query(
            value = "select * from contact_group where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))"
                    + " order by deleted_at desc, id desc",
            countQuery = "select count(*) from contact_group where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))",
            nativeQuery = true)
    Page<ContactGroup> findAllDeleted(@Param("owner") UUID owner, Pageable page);

    @Query(
            value = "select id from contact_group where deleted_at is not null and deleted_at < :cutoff limit 500",
            nativeQuery = true)
    List<UUID> findDeletedBefore(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query(value = "delete from contact_group where id in (:ids) and deleted_at is not null", nativeQuery = true)
    int purge(@Param("ids") List<UUID> ids);
}
