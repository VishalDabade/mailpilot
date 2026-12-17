package com.mailpilot.identity.account.domain;

import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PermissionRepository extends JpaRepository<Permission, String> {

    List<Permission> findAllByOrderBySortOrder();

    /** Codes nobody holds at the moment. */
    @Query(
            "select p.code from Permission p where p.status = com.mailpilot.identity.account.domain.Permission.Status.INACTIVE")
    Set<String> inactiveCodes();
}
