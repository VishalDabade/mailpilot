package com.mailpilot.delivery.provider.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface EmailProviderRepository extends JpaRepository<EmailProvider, UUID> {

    List<EmailProvider> findAllByOrderByNameAscIdAsc();

    Optional<EmailProvider> findFirstByIsDefaultTrue();

    /** The sending domains that send through this provider, by name. */
    @Query(
            value = "select name from sending_domain where provider_id = :id and deleted_at is null order by name",
            nativeQuery = true)
    List<String> domainsUsing(@Param("id") UUID id);

    @Query("select count(p) > 0 from EmailProvider p where lower(p.name) = lower(:name) and p.id <> :except")
    boolean nameTaken(@Param("name") String name, @Param("except") UUID except);

    /** The last connection test; leaves the version alone. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update email_provider set last_test_at = :at, last_test_ok = :ok, last_test_message = :message"
                    + " where id = :id",
            nativeQuery = true)
    int recordTest(
            @Param("id") UUID id, @Param("at") Instant at, @Param("ok") boolean ok, @Param("message") String message);

    /** Settings changed: the earlier test no longer says anything. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update email_provider set last_test_at = null, last_test_ok = null, last_test_message = null"
                    + " where id = :id",
            nativeQuery = true)
    int forgetTest(@Param("id") UUID id);
}
