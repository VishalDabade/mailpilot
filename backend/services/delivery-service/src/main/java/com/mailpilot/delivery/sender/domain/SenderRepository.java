package com.mailpilot.delivery.sender.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface SenderRepository extends JpaRepository<Sender, UUID> {

    List<Sender> findAllByOrderByEmailAsc();

    Optional<Sender> findFirstByIsDefaultTrue();

    long countByDomainId(UUID domainId);

    @Query("select count(s) > 0 from Sender s where lower(s.email) = lower(:email)")
    boolean emailTaken(@Param("email") String email);

    /** Senders whose domain is not added or not verified. */
    @Query(
            value = "select count(*) from sender s left join sending_domain d on d.id = s.domain_id"
                    + " where d.id is null or d.status <> 'VERIFIED'",
            nativeQuery = true)
    long countNotOnVerifiedDomain();

    /** A domain was added: the senders with addresses on it belong to it now. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update sender set domain_id = :domain where domain_id is null"
                    + " and lower(split_part(email, '@', 2)) = :name",
            nativeQuery = true)
    int link(@Param("domain") UUID domain, @Param("name") String name);

    /** A domain was deleted (verification optional): its senders stay, without a domain. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update sender set domain_id = null where domain_id = :domain", nativeQuery = true)
    int unlink(@Param("domain") UUID domain);
}
