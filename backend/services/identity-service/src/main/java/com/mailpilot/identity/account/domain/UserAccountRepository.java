package com.mailpilot.identity.account.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    @Query("select u from UserAccount u where u.emailNormalized = :emailNormalized and u.deletedAt is null")
    Optional<UserAccount> findActiveByEmail(String emailNormalized);

    /** People of one company (user_account is not tenant-filtered: login must find users first). */
    @Query(
            """
            select u from UserAccount u
            where u.tenantId = :tenantId and u.deletedAt is null
              and (:status is null or u.status = :status)
              and (:search is null or lower(u.name) like :search or u.emailNormalized like :search)""")
    Page<UserAccount> findInTenant(UUID tenantId, UserStatus status, String search, Pageable pageable);

    /** Platform users (no company). */
    @Query(
            """
            select u from UserAccount u
            where u.tenantId is null and u.userType = com.mailpilot.common.security.UserType.PLATFORM
              and u.deletedAt is null
              and (:status is null or u.status = :status)
              and (:search is null or lower(u.name) like :search or u.emailNormalized like :search)""")
    Page<UserAccount> findPlatformUsers(UserStatus status, String search, Pageable pageable);

    @Query("select u from UserAccount u where u.id = :id and u.tenantId is null"
            + " and u.userType = com.mailpilot.common.security.UserType.PLATFORM and u.deletedAt is null")
    Optional<UserAccount> findPlatformUser(UUID id);

    @Query("select u from UserAccount u where u.id = :id and u.tenantId = :tenantId and u.deletedAt is null")
    Optional<UserAccount> findInTenant(UUID tenantId, UUID id);
}
