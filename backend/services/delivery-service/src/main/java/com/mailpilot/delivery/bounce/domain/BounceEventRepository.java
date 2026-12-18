package com.mailpilot.delivery.bounce.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BounceEventRepository extends JpaRepository<BounceEvent, UUID>, JpaSpecificationExecutor<BounceEvent> {

    boolean existsBySourceRef(String sourceRef);

    /** Soft bounces of an address since then, on different sends (a send counts once). */
    @Query(
            value = "select count(distinct coalesce(job_id, id)) from bounce_event"
                    + " where email = :email and kind = 'SOFT' and occurred_at >= :since",
            nativeQuery = true)
    long softSendsSince(@Param("email") String email, @Param("since") Instant since);

    /** Per From domain since then: [domain, kind, count]. */
    @Query(
            value = "select from_domain, kind, count(*) from bounce_event"
                    + " where occurred_at >= :since and from_domain is not null group by from_domain, kind",
            nativeQuery = true)
    List<Object[]> countByDomainAndKind(@Param("since") Instant since);

    /** Emails sent per From domain since then: [domain, count]. */
    @Query(
            value = "select lower(substring(j.from_email from position('@' in j.from_email) + 1)), count(*)"
                    + " from send_message m join send_job j on j.id = m.job_id"
                    + " where m.sent_at >= :since and j.from_email is not null group by 1",
            nativeQuery = true)
    List<Object[]> sentByDomain(@Param("since") Instant since);

    Page<BounceEvent> findAllByOrderByOccurredAtDesc(Pageable page);

    /** Per kind for one campaign: [kind, count]. */
    @Query(
            value = "select kind, count(*) from bounce_event where campaign_id = :campaign group by kind",
            nativeQuery = true)
    List<Object[]> countByKindForCampaign(@Param("campaign") UUID campaign);
}
