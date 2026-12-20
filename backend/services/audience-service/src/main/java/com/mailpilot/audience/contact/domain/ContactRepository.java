package com.mailpilot.audience.contact.domain;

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

public interface ContactRepository extends JpaRepository<Contact, UUID>, JpaSpecificationExecutor<Contact> {

    /**
     * Live contacts with this address. An address is unique per owner (created_by), so several people may each
     * have a contact with it.
     */
    @Query("select c from Contact c where lower(c.email) = lower(:email)")
    List<Contact> findAllByEmail(@Param("email") String email);

    /**
     * Live contacts with any of these addresses (given in lower case), e.g. one import batch; with an owner,
     * only that person's.
     */
    @Query("select c from Contact c where lower(c.email) in :emails"
            + " and (cast(:owner as uuid) is null or c.createdBy = :owner)")
    List<Contact> findAllByEmails(
            @Param("emails") Collection<String> lowerCaseEmails, @Param("owner") java.util.UUID owner);

    /** A deleted contact (normal queries hide them). */
    @Query(value = "select * from contact where id = :id and deleted_at is not null", nativeQuery = true)
    Optional<Contact> findDeleted(@Param("id") UUID id);

    @Query(
            value = "select * from contact where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))"
                    + " order by deleted_at desc, id desc",
            countQuery = "select count(*) from contact where deleted_at is not null"
                    + " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))",
            nativeQuery = true)
    Page<Contact> findAllDeleted(@Param("owner") UUID owner, Pageable page);

    /** Contacts deleted before {@code cutoff}, to remove for good. */
    @Query(
            value = "select id from contact where deleted_at is not null and deleted_at < :cutoff limit 500",
            nativeQuery = true)
    List<UUID> findDeletedBefore(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query(value = "delete from contact where id in (:ids) and deleted_at is not null", nativeQuery = true)
    int purge(@Param("ids") List<UUID> ids);

    /** Takes a custom field's value off every contact, when the field is deleted. */
    @Modifying
    @Query(value = "update contact set custom = custom - :key where jsonb_exists(custom, :key)", nativeQuery = true)
    int removeCustomValue(@Param("key") String key);

    @Query(
            value = "select distinct country from contact where deleted_at is null and country is not null"
                    + " order by country",
            nativeQuery = true)
    List<String> usedCountries();

    interface Owner {
        UUID getId();

        String getName();
    }

    @Query(
            value = "select distinct on (created_by) created_by as id, owner_name as name from contact"
                    + " where deleted_at is null order by created_by, created_at desc",
            nativeQuery = true)
    List<Owner> owners();
}
