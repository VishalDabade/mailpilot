package com.mailpilot.identity.account.domain;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(String code);

    /** Live roles only (Role's restriction), case-insensitive. */
    Optional<Role> findByNameIgnoreCase(String name);

    /** Drops grants of permissions a newer MailPilot no longer has. */
    @Modifying
    @Query(value = "delete from role_permission where permission not in (:codes)", nativeQuery = true)
    int removeGrantsOutside(@Param("codes") Collection<String> codes);

    /** Drops user exceptions for permissions a newer MailPilot no longer has. */
    @Modifying
    @Query(value = "delete from user_permission where permission not in (:codes)", nativeQuery = true)
    int removeOverridesOutside(@Param("codes") Collection<String> codes);
}
