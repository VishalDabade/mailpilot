package com.mailpilot.identity.access.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    @Query("select r from Role r where r.tenantId is null and r.code = :code")
    Optional<Role> findSystemRole(String code);

    @Query("select r from Role r where r.tenantId is null order by r.name")
    List<Role> findSystemRoles();

    @Query("select r from Role r where r.tenantId = :tenantId order by r.name")
    List<Role> findCustomRoles(UUID tenantId);

    @Query("select r from Role r where r.id = :id and (r.tenantId is null or r.tenantId = :tenantId)")
    Optional<Role> findUsable(UUID tenantId, UUID id);
}
