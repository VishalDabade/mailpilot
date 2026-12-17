package com.mailpilot.audience.list.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Members are changed in bulk, in the database: up to 1,000 contacts in one statement. Only live
 * contacts are added, and when {@code owner} is given only contacts that person created (the caller's
 * contact scope).
 */
public interface ListMemberRepository extends JpaRepository<ListMember, ListMember.Key> {

    /**
     * Puts the contacts on the list; those already on it stay as they were.
     *
     * @return the contacts that were added
     */
    @Modifying
    @Query(
            value = "insert into list_member (list_id, contact_id, added_at, added_by, source)"
                    + " select :list, c.id, :at, :by, :source from contact c"
                    + " where c.id in (:ids) and c.deleted_at is null"
                    + " and (cast(:owner as uuid) is null or c.created_by = cast(:owner as uuid))"
                    + " on conflict (list_id, contact_id) do nothing",
            nativeQuery = true)
    int add(
            @Param("list") UUID listId,
            @Param("ids") Collection<UUID> contactIds,
            @Param("owner") UUID owner,
            @Param("at") Instant at,
            @Param("by") UUID by,
            @Param("source") String source);

    /** Of these contacts, the live ones the caller reaches. */
    @Query(
            value = "select c.id from contact c where c.id in (:ids) and c.deleted_at is null"
                    + " and (cast(:owner as uuid) is null or c.created_by = cast(:owner as uuid))",
            nativeQuery = true)
    List<UUID> reachable(@Param("ids") Collection<UUID> contactIds, @Param("owner") UUID owner);

    /** Of these contacts, those on the list. */
    @Query("select m.key.contactId from ListMember m where m.key.listId = :list and m.key.contactId in :ids")
    List<UUID> onList(@Param("list") UUID listId, @Param("ids") Collection<UUID> contactIds);

    @Modifying
    @Query("delete from ListMember m where m.key.listId = :list and m.key.contactId in :ids")
    int remove(@Param("list") UUID listId, @Param("ids") Collection<UUID> contactIds);

    interface ListCount {
        UUID getListId();

        long getContacts();

        long getSubscribed();
    }

    /** Live contacts per list, and how many of them are subscribed. */
    @Query(
            value = "select m.list_id as listId, count(*) as contacts,"
                    + " count(*) filter (where c.status = 'SUBSCRIBED') as subscribed"
                    + " from list_member m join contact c on c.id = m.contact_id and c.deleted_at is null"
                    + " where m.list_id in (:lists) group by m.list_id",
            nativeQuery = true)
    List<ListCount> countPerList(@Param("lists") Collection<UUID> listIds);

    interface ContactListRef {
        UUID getId();

        String getName();

        Instant getAddedAt();
    }

    /** The live lists a contact is on, by name; {@code owner} limits them to one creator. */
    @Query(
            value = "select l.id as id, l.name as name, m.added_at as addedAt from list_member m"
                    + " join contact_list l on l.id = m.list_id and l.deleted_at is null"
                    + " where m.contact_id = :contact"
                    + " and (cast(:owner as uuid) is null or l.created_by = cast(:owner as uuid))"
                    + " order by lower(l.name)",
            nativeQuery = true)
    List<ContactListRef> listsOf(@Param("contact") UUID contactId, @Param("owner") UUID owner);
}
