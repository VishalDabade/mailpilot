package com.mailpilot.identity.access.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Every query names the tenant (null for platform users); the SQL tenant guard enforces it. */
public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, UUID> {

    List<RoleAssignment> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<RoleAssignment> findByTenantIdIsNullAndUserId(UUID userId);

    List<RoleAssignment> findByTenantId(UUID tenantId);

    long countByTenantIdAndRole_Id(UUID tenantId, UUID roleId);
}
