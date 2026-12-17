package com.mailpilot.identity.account.domain;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Soft-deleted accounts (cancelled invitations) are never returned (UserAccount's restriction). */
public interface UserAccountRepository extends JpaRepository<UserAccount, UUID>, JpaSpecificationExecutor<UserAccount> {

    Optional<UserAccount> findByEmail(String normalizedEmail);

    boolean existsByEmail(String normalizedEmail);

    long count();

    /** Users holding the role in one of the statuses, e.g. active Super Admins. */
    @Query(
            "select count(distinct u) from UserAccount u join u.roles r where r.code = :roleCode and u.status in :statuses")
    long countWithRole(@Param("roleCode") String roleCode, @Param("statuses") Collection<UserStatus> statuses);

    /** [roleId, userCount] for every role that has users. */
    @Query("select r.id, count(u) from UserAccount u join u.roles r group by r.id")
    java.util.List<Object[]> countUsersPerRole();

    /** Users holding the role, by name. */
    @Query("select u from UserAccount u join u.roles r where r.id = :roleId order by u.name")
    java.util.List<UserAccount> findHolders(@Param("roleId") UUID roleId);
}
