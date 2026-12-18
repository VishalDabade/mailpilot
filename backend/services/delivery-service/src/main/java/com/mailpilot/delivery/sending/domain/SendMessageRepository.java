package com.mailpilot.delivery.sending.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SendMessageRepository extends JpaRepository<SendMessage, UUID> {

    /** Messages due now: queued, deferred until now, or left half-sent by a worker that stopped. */
    @Query(
            value = "select id from send_message where job_id = :job and (status = 'QUEUED'"
                    + " or (status = 'DEFERRED' and next_attempt_at <= :now)"
                    + " or (status = 'SENDING' and locked_until < :now))"
                    + " order by next_attempt_at, id limit :n for update skip locked",
            nativeQuery = true)
    List<UUID> due(@Param("job") UUID job, @Param("now") Instant now, @Param("n") int n);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update send_message set status = 'SENDING', locked_until = :until, updated_at = :now"
                    + " where id in (:ids)",
            nativeQuery = true)
    int claim(@Param("ids") Collection<UUID> ids, @Param("until") Instant until, @Param("now") Instant now);

    @Query(
            value = "select contact_id from send_message where job_id = :job and contact_id in (:ids)",
            nativeQuery = true)
    List<UUID> present(@Param("job") UUID job, @Param("ids") Collection<UUID> ids);

    /** Emails of a send not finished yet (queued, deferred or reserved). */
    @Query(
            value = "select * from send_message where job_id = :job and status in ('QUEUED', 'DEFERRED', 'SENDING')",
            nativeQuery = true)
    List<SendMessage> unfinished(@Param("job") UUID job);

    /** The next time a deferred email of the send is due again, if any. */
    @Query(
            value = "select min(next_attempt_at) from send_message where job_id = :job and status = 'DEFERRED'",
            nativeQuery = true)
    Instant nextRetry(@Param("job") UUID job);

    /** The last email sent to an address since then (a bounce report that does not say which it was). */
    @Query(
            value = "select * from send_message where lower(email) = :email and sent_at >= :since"
                    + " order by sent_at desc limit 1",
            nativeQuery = true)
    java.util.Optional<SendMessage> lastSentTo(@Param("email") String email, @Param("since") Instant since);

    /** Emails the provider accepted since then (its sending limits). */
    @Query(
            value = "select count(*) from send_message where provider_id = :provider and sent_at >= :since",
            nativeQuery = true)
    long sentSince(@Param("provider") UUID provider, @Param("since") Instant since);

    /** Messages per status: [status, count]. */
    @Query(value = "select status, count(*) from send_message where job_id = :job group by status", nativeQuery = true)
    List<Object[]> countByStatus(@Param("job") UUID job);

    @Query(
            value = "select * from send_message where job_id = :job"
                    + " and (cast(:status as text) is null or status = cast(:status as text))"
                    + " and (cast(:q as text) is null or lower(email) like cast(:q as text))"
                    + " order by updated_at desc, id desc",
            countQuery = "select count(*) from send_message where job_id = :job"
                    + " and (cast(:status as text) is null or status = cast(:status as text))"
                    + " and (cast(:q as text) is null or lower(email) like cast(:q as text))",
            nativeQuery = true)
    Page<SendMessage> log(@Param("job") UUID job, @Param("status") String status, @Param("q") String q, Pageable page);
}
