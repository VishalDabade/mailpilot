package com.mailpilot.identity.team.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Tenant-filtered automatically (@TenantId). */
public interface TeamRepository extends JpaRepository<Team, UUID> {

    List<Team> findByDeletedAtIsNullOrderByNameAsc();

    boolean existsByNameIgnoreCaseAndDeletedAtIsNull(String name);
}
