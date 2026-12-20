package com.mailpilot.audience.importing.domain;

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

public interface ContactImportRepository extends JpaRepository<ContactImport, UUID> {

    /** Newest first; {@code owner} limits them to one person's imports. */
    @Query("select i from ContactImport i where (:owner is null or i.createdBy = :owner) order by i.createdAt desc")
    Page<ContactImport> history(@Param("owner") UUID owner, Pageable page);

    /**
     * Takes the oldest queued import for this worker (others skip it) and marks it running.
     *
     * @return its id, if any was waiting
     */
    @Query(
            value = "with claimed as (update contact_import set status = 'RUNNING',"
                    + " started_at = coalesce(started_at, :now), version = version + 1"
                    + " where id = (select id from contact_import where status = 'QUEUED'"
                    + " order by queued_at limit 1 for update skip locked) returning id)"
                    + " select id from claimed",
            nativeQuery = true)
    Optional<UUID> claimNext(@Param("now") Instant now);

    /** After a restart: runs that were going on are queued again and carry on where they were. */
    @Modifying
    @Query(
            value = "update contact_import set status = 'QUEUED', version = version + 1 where status = 'RUNNING'",
            nativeQuery = true)
    int requeueRunning();

    /** Uploads never started, to remove with their files. */
    @Query("select i from ContactImport i where i.status = 'UPLOADED' and i.createdAt < :before")
    List<ContactImport> abandoned(@Param("before") Instant before);

    @Query(value = "select cancel_requested from contact_import where id = :id", nativeQuery = true)
    boolean cancelRequested(@Param("id") UUID id);

    /** Ends an import still waiting. @return 1 if it was waiting */
    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_import set status = 'CANCELLED', finished_at = :at, version = version + 1"
                    + " where id = :id and status = 'QUEUED'",
            nativeQuery = true)
    int cancelQueued(@Param("id") UUID id, @Param("at") Instant at);

    /** Asks a running import to stop after its current rows. @return 1 if it was running */
    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_import set cancel_requested = true where id = :id and status = 'RUNNING'",
            nativeQuery = true)
    int requestCancel(@Param("id") UUID id);

    @Modifying(clearAutomatically = true)
    @Query(value = "update contact_import set file_key = null where id = :id", nativeQuery = true)
    int fileRemoved(@Param("id") UUID id);

    @Modifying
    @Query(value = "update contact_import set total_rows = :rows where id = :id", nativeQuery = true)
    int counted(@Param("id") UUID id, @Param("rows") int rows);

    /** Saves a batch's results; {@code nextRow} is the last file row handled, where a restart carries on. */
    // Checkstyle ParameterNumber: one bind parameter per column the query writes.
    @SuppressWarnings("checkstyle:ParameterNumber")
    @Modifying
    @Query(
            value = "update contact_import set next_row = :nextRow, created_count = created_count + :created,"
                    + " updated_count = updated_count + :updated, skipped_count = skipped_count + :skipped,"
                    + " failed_count = failed_count + :failed where id = :id",
            nativeQuery = true)
    int progressed(
            @Param("id") UUID id,
            @Param("nextRow") int nextRow,
            @Param("created") int created,
            @Param("updated") int updated,
            @Param("skipped") int skipped,
            @Param("failed") int failed);

    /** Ends a run. */
    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_import set status = :status, message = :message, finished_at = :at,"
                    + " file_key = null, version = version + 1 where id = :id",
            nativeQuery = true)
    int finished(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("message") String message,
            @Param("at") Instant at);
}
