package com.mailpilot.delivery.report.application;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Unsubscribes by the link in a campaign email (T-03), from audience-service, for campaign reports. */
@Service
public class CampaignUnsubscribes {

    public static final String UNSUBSCRIBED = "audience.contact.unsubscribed.v1";

    /** What audience-service sends. */
    public record Unsubscribed(UUID contactId, UUID campaignId, Instant occurredAt) {}

    private final NamedParameterJdbcTemplate jdbc;

    public CampaignUnsubscribes(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Counted once per campaign and contact. */
    @Transactional
    public void record(Unsubscribed u) {
        if (u.contactId() == null || u.campaignId() == null) {
            return;
        }
        jdbc.update(
                "insert into campaign_unsubscribe (campaign_id, contact_id, occurred_at) values (:c, :k, :at)"
                        + " on conflict do nothing",
                new MapSqlParameterSource()
                        .addValue("c", u.campaignId())
                        .addValue("k", u.contactId())
                        .addValue("at", Timestamp.from(u.occurredAt() == null ? Instant.now() : u.occurredAt())));
    }
}
