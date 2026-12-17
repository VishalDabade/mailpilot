package com.mailpilot.audience.bulk.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BulkActionRepository extends JpaRepository<BulkAction, UUID> {

    /** Newest first; {@code owner} limits them to one person's actions. */
    @Query("select b from BulkAction b where (:owner is null or b.createdBy = :owner) order by b.createdAt desc")
    Page<BulkAction> history(@Param("owner") UUID owner, Pageable page);

    /** Whether this person has an action waiting or running. */
    @Query(
            value = "select exists (select 1 from contact_bulk_action where created_by = :owner"
                    + " and status in ('QUEUED', 'RUNNING'))",
            nativeQuery = true)
    boolean hasOpen(@Param("owner") UUID owner);

    /** Takes the oldest queued action (other workers skip it) and marks it running. */
    @Query(
            value = "with claimed as (update contact_bulk_action set status = 'RUNNING',"
                    + " started_at = coalesce(started_at, :now), version = version + 1"
                    + " where id = (select id from contact_bulk_action where status = 'QUEUED'"
                    + " order by created_at limit 1 for update skip locked) returning id)"
                    + " select id from claimed",
            nativeQuery = true)
    Optional<UUID> claimNext(@Param("now") Instant now);

    /** Takes this action, if it is still waiting. */
    @Query(
            value = "with claimed as (update contact_bulk_action set status = 'RUNNING', started_at = :now,"
                    + " version = version + 1 where id = :id and status = 'QUEUED' returning id)"
                    + " select id from claimed",
            nativeQuery = true)
    Optional<UUID> claim(@Param("id") UUID id, @Param("now") Instant now);

    /** After a restart: actions that were running carry on from their last batch. */
    @Modifying
    @Query(
            value = "update contact_bulk_action set status = 'QUEUED', version = version + 1"
                    + " where status = 'RUNNING'",
            nativeQuery = true)
    int requeueRunning();

    /** The contacts at these places of the action, in order. */
    @Query(
            value = "select contact_id from contact_bulk_target where bulk_id = :id"
                    + " and position >= :from and position < :to order by position",
            nativeQuery = true)
    List<UUID> targets(@Param("id") UUID id, @Param("from") int from, @Param("to") int to);

    @Modifying
    @Query(
            value = "update contact_bulk_action set next_position = :next,"
                    + " changed_count = changed_count + :changed, skipped_count = skipped_count + :skipped,"
                    + " version = version + 1 where id = :id",
            nativeQuery = true)
    int progressed(
            @Param("id") UUID id,
            @Param("next") int next,
            @Param("changed") int changed,
            @Param("skipped") int skipped);

    @Query(value = "select cancel_requested from contact_bulk_action where id = :id", nativeQuery = true)
    boolean cancelRequested(@Param("id") UUID id);

    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_bulk_action set cancel_requested = true, version = version + 1"
                    + " where id = :id and status in ('QUEUED', 'RUNNING')",
            nativeQuery = true)
    int requestCancel(@Param("id") UUID id);

    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_bulk_action set status = :status, message = :message, finished_at = :at,"
                    + " version = version + 1 where id = :id",
            nativeQuery = true)
    int finished(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("message") String message,
            @Param("at") Instant at);

    @Modifying
    @Query(value = "delete from contact_bulk_target where bulk_id = :id", nativeQuery = true)
    int dropTargets(@Param("id") UUID id);
}
