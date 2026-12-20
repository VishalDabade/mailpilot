package com.mailpilot.delivery.sender.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface SendingDomainRepository extends JpaRepository<SendingDomain, UUID> {

    List<SendingDomain> findAllByOrderByNameAsc();

    Optional<SendingDomain> findByName(String name);

    @Query(value = "select id from sending_domain order by name", nativeQuery = true)
    List<UUID> allIds();

    /** The result of a DNS check; leaves the version alone. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update sending_domain set status = :status, ownership_ok = :ownership, dkim_ok = :dkim,"
                    + " spf_ok = :spf, dmarc_ok = :dmarc, spf_found = :spfFound, dmarc_found = :dmarcFound,"
                    + " check_problem = :problem, last_checked_at = :at,"
                    + " verified_at = case when :status = 'VERIFIED' and verified_at is null then :at"
                    + " else verified_at end"
                    + " where id = :id",
            nativeQuery = true)
    // Checkstyle ParameterNumber: one bind parameter per column the query writes.
    @SuppressWarnings("checkstyle:ParameterNumber")
    int recordCheck(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("ownership") boolean ownership,
            @Param("dkim") boolean dkim,
            @Param("spf") boolean spf,
            @Param("dmarc") boolean dmarc,
            @Param("spfFound") String spfFound,
            @Param("dmarcFound") String dmarcFound,
            @Param("problem") String problem,
            @Param("at") Instant at);

    /** The provider DKIM selectors found by a check; leaves the version alone. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update sending_domain set provider_dkim_found = :found where id = :id", nativeQuery = true)
    int recordProviderDkim(@Param("id") UUID id, @Param("found") String found);

    /** The provider DKIM selector a person typed (null clears it). */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update sending_domain set dkim_custom_selector = :selector where id = :id", nativeQuery = true)
    int setCustomSelector(@Param("id") UUID id, @Param("selector") String selector);

    /** The DNS could not be asked: keep the results, say why. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update sending_domain set check_problem = :problem, last_checked_at = :at where id = :id",
            nativeQuery = true)
    int recordLookupFailure(@Param("id") UUID id, @Param("problem") String problem, @Param("at") Instant at);

    /** The domain's own tracking host (T-02), once its CNAME was found. */
    @Query(
            value = "select tracking_host from sending_domain where name = :name and tracking_ok"
                    + " and tracking_host is not null",
            nativeQuery = true)
    Optional<String> trackingHostFor(@Param("name") String name);

    @Transactional
    @Modifying
    @Query(value = "update sending_domain set tracking_ok = :ok where id = :id", nativeQuery = true)
    int recordTracking(@Param("id") UUID id, @Param("ok") Boolean ok);
}
