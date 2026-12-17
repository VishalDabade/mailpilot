package com.mailpilot.delivery.sending.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SendJobRepository extends JpaRepository<SendJob, UUID> {

    Optional<SendJob> findFirstByCampaignIdOrderByCreatedAtDesc(UUID campaignId);

    /** The next send to work on, reserved for this worker (others skip it). */
    @Query(
            value = "select id from send_job where status in ('READY', 'SENDING')"
                    + " and (locked_until is null or locked_until < :now)"
                    + " order by priority desc, created_at limit 1 for update skip locked",
            nativeQuery = true)
    List<UUID> nextDue(@Param("now") Instant now);

    @Modifying
    @Query(value = "update send_job set locked_until = :until where id = :id", nativeQuery = true)
    int lock(@Param("id") UUID id, @Param("until") Instant until);

    /** The provider the send goes through now (the default may have changed since it started). */
    @Modifying
    @Query(value = "update send_job set provider_id = :provider where id = :id", nativeQuery = true)
    int useProvider(@Param("id") UUID id, @Param("provider") UUID provider);
}
