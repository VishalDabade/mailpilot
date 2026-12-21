package com.mailpilot.delivery.bounce.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface BounceMailboxRepository extends JpaRepository<BounceMailbox, UUID> {

    List<BounceMailbox> findAllByDeletedAtIsNullOrderByNameAsc();

    Optional<BounceMailbox> findByIdAndDeletedAtIsNull(UUID id);

    @Query(
            value = "select count(*) > 0 from bounce_mailbox where lower(name) = lower(:name) and deleted_at is null"
                    + " and id <> :id",
            nativeQuery = true)
    boolean nameTaken(@Param("name") String name, @Param("id") UUID id);

    /** A read: where it got to, and how it went. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update bounce_mailbox set uid_validity = :validity, last_uid = :uid, graph_cursor = :cursor,"
                    + " checked_at = :at,"
                    + " check_ok = true, check_message = :message, reports_found = reports_found + :found,"
                    + " replies_found = replies_found + :replies"
                    + " where id = :id",
            nativeQuery = true)
    int recordRead(
            @Param("id") UUID id,
            @Param("validity") Long validity,
            @Param("uid") Long uid,
            @Param("cursor") String cursor,
            @Param("at") Instant at,
            @Param("message") String message,
            @Param("found") int found,
            @Param("replies") int replies);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update bounce_mailbox set checked_at = :at, check_ok = false, check_message = :message"
                    + " where id = :id",
            nativeQuery = true)
    int recordFailure(@Param("id") UUID id, @Param("at") Instant at, @Param("message") String message);

    /** The settings changed: read again from the start (the last days). */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    "update bounce_mailbox set uid_validity = null, last_uid = null, graph_cursor = null, checked_at = null,"
                            + " check_ok = null, check_message = null where id = :id",
            nativeQuery = true)
    int restartReading(@Param("id") UUID id);
}
