package com.mailpilot.platform.tenant.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Keyed by tenant id; Hibernate's by-id SQL filters on {@code tenant_id}, which satisfies the tenant guard. */
public interface OrganizationProfileRepository extends JpaRepository<OrganizationProfile, UUID> {}
