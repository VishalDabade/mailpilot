package com.mailpilot.platform.subscription.domain;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Tenant-filtered automatically (Hibernate {@code @TenantId}). */
public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

    Optional<Subscription> findFirstByStatusIn(Collection<SubscriptionStatus> statuses);
}
