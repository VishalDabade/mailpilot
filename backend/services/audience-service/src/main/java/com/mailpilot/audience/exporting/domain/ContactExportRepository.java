package com.mailpilot.audience.exporting.domain;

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

public interface ContactExportRepository extends JpaRepository<ContactExport, UUID> {

    /** Newest first; {@code owner} limits them to one person's exports. */
    @Query("select e from ContactExport e where (:owner is null or e.createdBy = :owner) order by e.createdAt desc")
    Page<ContactExport> history(@Param("owner") UUID owner, Pageable page);

    /** Takes the oldest queued export (other workers skip it) and marks it running. */
    @Query(
            value = "with claimed as (update contact_export set status = 'RUNNING', started_at = :now,"
                    + " written_rows = 0, version = version + 1"
                    + " where id = (select id from contact_export where status = 'QUEUED'"
                    + " order by created_at limit 1 for update skip locked) returning id)"
                    + " select id from claimed",
            nativeQuery = true)
    Optional<UUID> claimNext(@Param("now") Instant now);

    /** Takes this export, if it is still waiting. */
    @Query(
            value = "with claimed as (update contact_export set status = 'RUNNING', started_at = :now,"
                    + " version = version + 1 where id = :id and status = 'QUEUED' returning id)"
                    + " select id from claimed",
            nativeQuery = true)
    Optional<UUID> claim(@Param("id") UUID id, @Param("now") Instant now);

    /** After a restart: exports that were running start again from the beginning. */
    @Modifying
    @Query(
            value = "update contact_export set status = 'QUEUED', version = version + 1 where status = 'RUNNING'",
            nativeQuery = true)
    int requeueRunning();

    @Modifying
    @Query(value = "update contact_export set written_rows = :rows where id = :id", nativeQuery = true)
    int progressed(@Param("id") UUID id, @Param("rows") int rows);

    // Checkstyle ParameterNumber: one bind parameter per column the query writes.
    @SuppressWarnings("checkstyle:ParameterNumber")
    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_export set status = 'DONE', written_rows = :rows, total_rows = :rows,"
                    + " file_key = :key, file_size = :size, finished_at = :at, expires_at = :expires,"
                    + " version = version + 1 where id = :id",
            nativeQuery = true)
    int done(
            @Param("id") UUID id,
            @Param("rows") int rows,
            @Param("key") String key,
            @Param("size") long size,
            @Param("at") Instant at,
            @Param("expires") Instant expires);

    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_export set status = 'FAILED', message = :message, finished_at = :at,"
                    + " version = version + 1 where id = :id",
            nativeQuery = true)
    int failed(@Param("id") UUID id, @Param("message") String message, @Param("at") Instant at);

    /** Files past their keeping time. */
    @Query("select e from ContactExport e where e.fileKey is not null and e.expiresAt < :now")
    List<ContactExport> expired(@Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query(
            value = "update contact_export set status = 'EXPIRED', file_key = null, version = version + 1"
                    + " where id = :id",
            nativeQuery = true)
    int expire(@Param("id") UUID id);
}
