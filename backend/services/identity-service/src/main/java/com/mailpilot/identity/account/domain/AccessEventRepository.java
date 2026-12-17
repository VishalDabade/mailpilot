package com.mailpilot.identity.account.domain;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AccessEventRepository extends JpaRepository<AccessEvent, UUID>, JpaSpecificationExecutor<AccessEvent> {

    @Modifying
    @Query("delete from AccessEvent e where e.occurredAt < :before")
    int deleteOlderThan(Instant before);
}
