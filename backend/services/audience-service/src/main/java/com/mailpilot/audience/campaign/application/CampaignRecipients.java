package com.mailpilot.audience.campaign.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.engagement.application.EngagementLog;
import com.mailpilot.audience.recipient.application.RecipientService;
import com.mailpilot.audience.recipient.application.RecipientViews.Selection;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.error.MailPilotException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who a campaign goes to, when it is sent (D-04): the contacts that receive at that moment (subscribed,
 * not suppressed, chosen and not left out), with what personalizing needs, handed to delivery-service in
 * batches. The last batch says how many there are in all.
 */
@Service
public class CampaignRecipients {

    public static final String SEND_REQUESTED = "campaign.campaign.send-requested.v1";
    public static final String RESOLVED = "audience.campaign-recipients.resolved.v1";
    public static final int BATCH = 500;

    private static final Logger LOG = LoggerFactory.getLogger(CampaignRecipients.class);

    /** The part of the send request this service needs. */
    public record SendRequested(UUID sendId, UUID campaignId, String name, UUID ownContactsOf, Audience audience) {}

    public record Audience(
            List<UUID> lists,
            List<UUID> groups,
            List<UUID> segments,
            List<UUID> excludeLists,
            List<UUID> excludeGroups,
            List<UUID> excludeSegments) {}

    /** One contact, with what the email may show or depend on. */
    public record Recipient(
            UUID contactId,
            String email,
            String firstName,
            String lastName,
            String phone,
            String company,
            String city,
            String country,
            Map<String, Object> custom,
            List<UUID> tags,
            List<UUID> lists) {}

    /**
     * One batch. {@code last}: no more follow; {@code total} is then the number of recipients in all.
     * {@code error}: the recipients could not be worked out (the send fails with it).
     */
    public record Resolved(
            UUID sendId,
            UUID campaignId,
            int batch,
            boolean last,
            int total,
            String error,
            List<Recipient> recipients) {}

    private final RecipientService recipients;
    private final NamedParameterJdbcTemplate jdbc;
    private final EventPublisher events;
    private final ObjectMapper json;
    private final EngagementLog engagement;

    public CampaignRecipients(
            RecipientService recipients,
            JdbcTemplate jdbc,
            EventPublisher events,
            ObjectMapper json,
            EngagementLog engagement) {
        this.recipients = recipients;
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.events = events;
        this.json = json;
        this.engagement = engagement;
    }

    @Transactional
    public void resolve(SendRequested r) {
        Audience a = r.audience() == null ? new Audience(null, null, null, null, null, null) : r.audience();
        Selection selection = new Selection(
                a.lists(), a.groups(), a.excludeLists(), a.excludeGroups(), a.segments(), a.excludeSegments());
        String subject = "campaign/" + r.campaignId();
        int[] batch = {0};
        int[] total = {0};
        try {
            recipients.checkForSending(selection);
        } catch (MailPilotException e) {
            LOG.info("Recipients of campaign {} could not be worked out: {}", r.campaignId(), e.getMessage());
            events.publish(
                    RESOLVED, subject, new Resolved(r.sendId(), r.campaignId(), 1, true, 0, e.getMessage(), List.of()));
            return;
        }
        Instant now = Instant.now();
        engagement.campaign(r.campaignId(), r.name(), now);
        try {
            recipients.forEachRecipient(selection, r.ownContactsOf(), BATCH, ids -> {
                List<Recipient> rows = load(ids);
                engagement.sent(r.campaignId(), ids, now);
                batch[0]++;
                total[0] += rows.size();
                events.publish(
                        RESOLVED, subject, new Resolved(r.sendId(), r.campaignId(), batch[0], false, 0, null, rows));
            });
        } catch (MailPilotException e) {
            LOG.info("Recipients of campaign {} could not be worked out: {}", r.campaignId(), e.getMessage());
            events.publish(
                    RESOLVED,
                    subject,
                    new Resolved(r.sendId(), r.campaignId(), batch[0] + 1, true, 0, e.getMessage(), List.of()));
            return;
        }
        events.publish(
                RESOLVED,
                subject,
                new Resolved(r.sendId(), r.campaignId(), batch[0] + 1, true, total[0], null, List.of()));
    }

    private List<Recipient> load(List<UUID> ids) {
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids);
        Map<UUID, List<UUID>> tags =
                groupBy("select contact_id, tag_id as id from contact_tag where contact_id in (:ids)", p);
        Map<UUID, List<UUID>> lists =
                groupBy("select contact_id, list_id as id from list_member where contact_id in (:ids)", p);
        List<Recipient> out = new ArrayList<>();
        jdbc.query(
                "select id, email, first_name, last_name, phone, company, city, country, custom::text as custom"
                        + " from contact where id in (:ids) order by id",
                p,
                rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    out.add(new Recipient(
                            id,
                            rs.getString("email"),
                            rs.getString("first_name"),
                            rs.getString("last_name"),
                            rs.getString("phone"),
                            rs.getString("company"),
                            rs.getString("city"),
                            rs.getString("country"),
                            custom(rs.getString("custom")),
                            tags.getOrDefault(id, List.of()),
                            lists.getOrDefault(id, List.of())));
                });
        return out;
    }

    private Map<UUID, List<UUID>> groupBy(String sql, MapSqlParameterSource p) {
        Map<UUID, List<UUID>> out = new HashMap<>();
        jdbc.query(sql, p, rs -> {
            out.computeIfAbsent(rs.getObject("contact_id", UUID.class), k -> new ArrayList<>())
                    .add(rs.getObject("id", UUID.class));
        });
        return out;
    }

    private Map<String, Object> custom(String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(text, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (JsonProcessingException unreadable) {
            // an unreadable stored value counts as no custom fields instead of failing the whole recipient list
            return Map.of();
        }
    }
}
