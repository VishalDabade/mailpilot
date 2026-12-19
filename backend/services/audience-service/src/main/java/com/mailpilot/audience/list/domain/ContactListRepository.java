package com.mailpilot.audience.list.domain;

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

public interface ContactListRepository extends JpaRepository<ContactList, UUID>, JpaSpecificationExecutor<ContactList> {

    /** A list of {@code owner} with this name: names are unique per person (user-level isolation). */
    @Query("select l from ContactList l where lower(l.name) = lower(:name) and l.createdBy = :owner")
    Optional<ContactList> findByName(@Param("name") String name, @Param("owner") UUID owner);

    /** Live lists by name, for pickers; {@code owner} limits them to one creator. */
    @Query("select l from ContactList l where (:owner is null or l.createdBy = :owner) order by lower(l.name)")
    List<ContactList> findAllByName(@Param("owner") UUID owner);

    /** A deleted list (normal queries hide them). */
    @Query(value = "select * from contact_list where id = :id and deleted_at is not null", nativeQuery = true)
    Optional<ContactList> findDeleted(@Param("id") UUID id);

    @Query(
            value = "select * from contact_list where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))"
                    + " order by deleted_at desc, id desc",
            countQuery = "select count(*) from contact_list where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))",
            nativeQuery = true)
    Page<ContactList> findAllDeleted(@Param("owner") UUID owner, Pageable page);

    /** Lists deleted before {@code cutoff}, to remove for good. */
    @Query(
            value = "select id from contact_list where deleted_at is not null and deleted_at < :cutoff limit 500",
            nativeQuery = true)
    List<UUID> findDeletedBefore(@Param("cutoff") Instant cutoff);

    /** Removes deleted lists for good; their members go with them. */
    @Modifying
    @Query(value = "delete from contact_list where id in (:ids) and deleted_at is not null", nativeQuery = true)
    int purge(@Param("ids") List<UUID> ids);
}
