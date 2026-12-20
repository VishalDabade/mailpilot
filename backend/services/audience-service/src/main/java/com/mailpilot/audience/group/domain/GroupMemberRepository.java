package com.mailpilot.audience.group.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Members are changed in bulk, in the database: each change and the timeline entry of every contact
 * concerned are written by one statement, however many contacts it takes. Only live contacts count, and
 * when {@code owner} is given only contacts that person created (the caller's contact scope).
 *
 * <p>The timeline entry of each contact: {@code type} with {@code details} (JSON), at {@code at}, by
 * {@code by} called {@code byName}.
 */
// Checkstyle ParameterNumber: one bind parameter per column the query writes.
@SuppressWarnings("checkstyle:ParameterNumber")
public interface GroupMemberRepository extends JpaRepository<GroupMember, GroupMember.Key> {

    String OWNER = " (cast(:owner as uuid) is null or c.created_by = cast(:owner as uuid)) ";

    String LOG_FROM = ", logged as (insert into audience_activity"
            + " (id, subject_type, subject_id, type, occurred_at, actor_id, actor_name, details)"
            + " select audience_uuid_v7(), 'CONTACT', contact_id, :type, :at, :by, :byName, cast(:details as jsonb)"
            + " from ";

    String ADD = "with added as (insert into group_member (group_id, contact_id, added_at, added_by, source)"
            + " select :group, x.id, :at, :by, :source from (";

    String ADDED = ") x on conflict (group_id, contact_id) do nothing returning contact_id)"
            + LOG_FROM
            + "added returning 1) select count(*) from logged";

    /** Of these contacts, how many are live and in the caller's reach. */
    @Query(
            value = "select count(*) from contact c where c.id in (:ids) and c.deleted_at is null and" + OWNER,
            nativeQuery = true)
    long reachable(@Param("ids") Collection<UUID> contactIds, @Param("owner") UUID owner);

    /** @return the contacts put in the group (not those in it already) */
    @Query(
            value = ADD
                    + "select c.id from contact c where c.id in (:ids) and c.deleted_at is null and"
                    + OWNER
                    + ADDED,
            nativeQuery = true)
    long add(
            @Param("group") UUID groupId,
            @Param("ids") Collection<UUID> contactIds,
            @Param("owner") UUID owner,
            @Param("source") String source,
            @Param("at") Instant at,
            @Param("by") UUID by,
            @Param("byName") String byName,
            @Param("type") String type,
            @Param("details") String details);

    /** How many different contacts the lists hold, live and in the caller's reach. */
    @Query(
            value = "select count(distinct m.contact_id) from list_member m"
                    + " join contact c on c.id = m.contact_id and c.deleted_at is null"
                    + " where m.list_id in (:lists) and"
                    + OWNER,
            nativeQuery = true)
    long countOnLists(@Param("lists") Collection<UUID> listIds, @Param("owner") UUID owner);

    /** Puts every contact of these lists in the group. */
    @Query(
            value = ADD
                    + "select distinct c.id from list_member m"
                    + " join contact c on c.id = m.contact_id and c.deleted_at is null"
                    + " where m.list_id in (:lists) and"
                    + OWNER
                    + ADDED,
            nativeQuery = true)
    long addFromLists(
            @Param("group") UUID groupId,
            @Param("lists") Collection<UUID> listIds,
            @Param("owner") UUID owner,
            @Param("source") String source,
            @Param("at") Instant at,
            @Param("by") UUID by,
            @Param("byName") String byName,
            @Param("type") String type,
            @Param("details") String details);

    /** Puts every contact of another group in this one (duplicating a group). */
    @Query(
            value = ADD
                    + "select c.id from group_member m"
                    + " join contact c on c.id = m.contact_id and c.deleted_at is null"
                    + " where m.group_id = :from and"
                    + OWNER
                    + ADDED,
            nativeQuery = true)
    long copy(
            @Param("group") UUID groupId,
            @Param("from") UUID fromGroupId,
            @Param("owner") UUID owner,
            @Param("source") String source,
            @Param("at") Instant at,
            @Param("by") UUID by,
            @Param("byName") String byName,
            @Param("type") String type,
            @Param("details") String details);

    /** @return the contacts taken out of the group */
    @Query(
            value = "with removed as (delete from group_member m where m.group_id = :group"
                    + " and m.contact_id in (:ids) and exists (select 1 from contact c where c.id = m.contact_id"
                    + " and c.deleted_at is null and"
                    + OWNER
                    + ") returning m.contact_id)"
                    + LOG_FROM
                    + "removed returning 1) select count(*) from logged",
            nativeQuery = true)
    long remove(
            @Param("group") UUID groupId,
            @Param("ids") Collection<UUID> contactIds,
            @Param("owner") UUID owner,
            @Param("at") Instant at,
            @Param("by") UUID by,
            @Param("byName") String byName,
            @Param("type") String type,
            @Param("details") String details);

    interface Moved {
        long getMoved();

        long getAdded();
    }

    /** Takes contacts out of {@code group} and puts them in {@code to} (where some may be already). */
    @Query(
            value = "with moved as (delete from group_member m where m.group_id = :group"
                    + " and m.contact_id in (:ids) and exists (select 1 from contact c where c.id = m.contact_id"
                    + " and c.deleted_at is null and"
                    + OWNER
                    + ") returning m.contact_id),"
                    + " added as (insert into group_member (group_id, contact_id, added_at, added_by, source)"
                    + " select :to, contact_id, :at, :by, 'MOVE' from moved"
                    + " on conflict (group_id, contact_id) do nothing returning contact_id)"
                    + LOG_FROM
                    + "moved returning 1)"
                    + " select (select count(*) from logged) as moved, (select count(*) from added) as added",
            nativeQuery = true)
    Moved move(
            @Param("group") UUID groupId,
            @Param("ids") Collection<UUID> contactIds,
            @Param("to") UUID toGroupId,
            @Param("owner") UUID owner,
            @Param("at") Instant at,
            @Param("by") UUID by,
            @Param("byName") String byName,
            @Param("type") String type,
            @Param("details") String details);

    interface GroupCount {
        UUID getGroupId();

        long getContacts();

        long getSubscribed();
    }

    /** Live contacts per group, and how many of them are subscribed. */
    @Query(
            value = "select m.group_id as groupId, count(*) as contacts,"
                    + " count(*) filter (where c.status = 'SUBSCRIBED') as subscribed"
                    + " from group_member m join contact c on c.id = m.contact_id and c.deleted_at is null"
                    + " where m.group_id in (:groups) group by m.group_id",
            nativeQuery = true)
    List<GroupCount> countPerGroup(@Param("groups") Collection<UUID> groupIds);

    interface ContactGroupRef {
        UUID getId();

        String getName();

        String getColor();

        Instant getAddedAt();
    }

    /** The live groups a contact is in, by name; {@code owner} limits them to one creator. */
    @Query(
            value = "select g.id as id, g.name as name, g.color as color, m.added_at as addedAt from group_member m"
                    + " join contact_group g on g.id = m.group_id and g.deleted_at is null"
                    + " where m.contact_id = :contact"
                    + " and (cast(:owner as uuid) is null or g.created_by = cast(:owner as uuid))"
                    + " order by lower(g.name)",
            nativeQuery = true)
    List<ContactGroupRef> groupsOf(@Param("contact") UUID contactId, @Param("owner") UUID owner);
}
