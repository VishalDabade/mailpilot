package com.mailpilot.campaign.campaign.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CampaignRepository extends JpaRepository<Campaign, UUID>, JpaSpecificationExecutor<Campaign> {

    /** Scheduled campaigns whose time has come, reserved for this timer (another instance skips them). */
    @org.springframework.data.jpa.repository.Query(
            value = "select id from campaign where status = 'SCHEDULED' and scheduled_at <= :now"
                    + " order by scheduled_at limit 20 for update skip locked",
            nativeQuery = true)
    java.util.List<UUID> dueNow(@org.springframework.data.repository.query.Param("now") java.time.Instant now);
}
