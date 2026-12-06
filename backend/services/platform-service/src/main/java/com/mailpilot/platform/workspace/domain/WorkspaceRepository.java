package com.mailpilot.platform.workspace.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Tenant-filtered automatically (Hibernate {@code @TenantId}). */
public interface WorkspaceRepository extends JpaRepository<Workspace, UUID> {

    List<Workspace> findByDeletedAtIsNullOrderByDefaultWorkspaceDescNameAsc();

    long countByDeletedAtIsNull();

    boolean existsBySlugAndDeletedAtIsNull(String slug);
}
