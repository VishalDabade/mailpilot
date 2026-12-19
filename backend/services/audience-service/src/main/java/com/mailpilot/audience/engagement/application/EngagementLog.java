package com.mailpilot.audience.engagement.application;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which campaigns each contact was sent, opened and clicked (T-04), for engagement conditions in segments.
 * A contact counts as sent a campaign when it is among the recipients worked out for it; a click counts as
 * an open too, as delivery-service reports it.
 */
@Service
public class EngagementLog {

    public static final int MAX_NAME = 200;
    public static final int MAX_URL = 2000;

    private final NamedParameterJdbcTemplate jdbc;

    public EngagementLog(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The campaign and its name, sent at {@code at}; a later name replaces the earlier. */
    @Transactional
    public void campaign(UUID campaignId, String name, Instant at) {
        jdbc.update(
                "insert into engagement_campaign (id, name, sent_at) values (:id, :name, :at)"
                        + " on conflict (id) do update set name = excluded.name",
                new MapSqlParameterSource("id", campaignId)
                        .addValue("name", name(name))
                        .addValue("at", Timestamp.from(at)));
    }

    /** These contacts are sent the campaign. */
    @Transactional
    public void sent(UUID campaignId, List<UUID> contactIds, Instant at) {
        if (contactIds.isEmpty()) {
            return;
        }
        jdbc.update(
                "insert into contact_campaign (contact_id, campaign_id, sent_at)"
                        + " select c.id, :campaign, :at from contact c where c.id in (:ids)"
                        + " on conflict (contact_id, campaign_id) do nothing",
                new MapSqlParameterSource("campaign", campaignId)
                        .addValue("at", Timestamp.from(at))
                        .addValue("ids", contactIds));
    }

    /**
     * An open, or a click on {@code url}, of the campaign by the contact (who exists). A campaign not seen
     * yet is added with the name given.
     */
    @Transactional
    public void engaged(UUID contactId, UUID campaignId, String campaignName, boolean click, String url, Instant at) {
        if (contactId == null || campaignId == null) {
            return;
        }
        MapSqlParameterSource p = new MapSqlParameterSource("contact", contactId)
                .addValue("campaign", campaignId)
                .addValue("name", name(campaignName))
                .addValue("at", Timestamp.from(at));
        jdbc.update(
                "insert into engagement_campaign (id, name, sent_at) values (:campaign, :name, :at)"
                        + " on conflict (id) do nothing",
                p);
        jdbc.update(
                "insert into contact_campaign (contact_id, campaign_id, sent_at, opened_at, clicked_at)"
                        + " values (:contact, :campaign, :at, :at, " + (click ? ":at" : "null") + ")"
                        + " on conflict (contact_id, campaign_id) do update set"
                        + " opened_at = coalesce(contact_campaign.opened_at, excluded.opened_at),"
                        + " clicked_at = coalesce(contact_campaign.clicked_at, excluded.clicked_at)",
                p);
        if (click && url != null && !url.isBlank()) {
            jdbc.update(
                    "insert into contact_click (contact_id, campaign_id, url, clicked_at)"
                            + " values (:contact, :campaign, :url, :at) on conflict do nothing",
                    p.addValue("url", url.length() <= MAX_URL ? url : url.substring(0, MAX_URL)));
        }
    }

    private static String name(String name) {
        String n = name == null || name.isBlank() ? "Campaign" : name.trim();
        return n.length() <= MAX_NAME ? n : n.substring(0, MAX_NAME);
    }
}
