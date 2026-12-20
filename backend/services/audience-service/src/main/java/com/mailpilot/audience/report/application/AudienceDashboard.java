package com.mailpilot.audience.report.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.report.application.ContactReports.ContactReport;
import com.mailpilot.audience.report.application.ContactReports.Day;
import com.mailpilot.audience.report.application.ContactReports.Filter;
import com.mailpilot.audience.report.application.ContactReports.Summary;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dashboard's contact figures (T-04): contacts now and by status, added, unsubscribed and active in the
 * period, growth each day, and the latest contact activity (sign-ups, status changes, opens and clicks).
 * The activity names contacts, so it is given only to people who may see contacts, and with an OWN scope
 * only for their own.
 */
@Service
public class AudienceDashboard {

    public static final String CONTACT_VIEW = "audience.contact.view";
    /** The dashboard; with the OWN scope its figures count only the caller's own records. */
    static final String DASHBOARD_VIEW = "dashboard.overview.view";

    public static final int RECENT = 8;

    /** Written out (not bound) so the partial index on these types is used. */
    static final String RECENT_TYPES = "('CREATED', 'STATUS_CHANGED', 'EMAIL_OPENED', 'EMAIL_CLICKED')";

    /** An activity entry with the contact it is about. */
    public record Recent(
            UUID id,
            UUID contactId,
            String email,
            String type,
            Instant occurredAt,
            String actorName,
            Map<String, Object> details) {}

    /** What exists, for the "Getting started" list (T-05): lists, groups and segments, and contacts imported. */
    public record Counts(long lists, long groups, long segments, long imported) {}

    /** @param recent null when the caller may not see contacts */
    public record Overview(
            LocalDate from,
            LocalDate to,
            String timeZone,
            Summary summary,
            List<Day> days,
            List<Recent> recent,
            Counts counts) {}

    private final ContactReports reports;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public AudienceDashboard(ContactReports reports, NamedParameterJdbcTemplate jdbc, ObjectMapper json) {
        this.reports = reports;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Overview overview(ReportPeriod p) {
        UUID owner = MailPilotSecurity.ownerLimit(DASHBOARD_VIEW).orElse(null);
        ContactReport r = reports.contacts(p, new Filter(null, null, null), owner);
        Optional<MailPilotPrincipal> me = MailPilotSecurity.currentUser();
        List<Recent> recent = me.filter(u -> u.hasPermission(CONTACT_VIEW))
                .map(u -> recent(u.ownRecordsOnly(CONTACT_VIEW) ? u.userId() : null))
                .orElse(null);
        return new Overview(r.from(), r.to(), r.timeZone(), r.summary(), r.days(), recent, counts(owner));
    }

    /** {@code owner}: only what that person created (OWN-scoped dashboard), or null for all. */
    private Counts counts(UUID owner) {
        String mine = " and (cast(:owner as uuid) is null or created_by = cast(:owner as uuid))";
        return jdbc.queryForObject(
                "select (select count(*) from contact_list where deleted_at is null" + mine + "),"
                        + " (select count(*) from contact_group where deleted_at is null" + mine + "),"
                        + " (select count(*) from segment where deleted_at is null" + mine + "),"
                        + " (select count(*) from contact where source = 'IMPORT' and deleted_at is null" + mine + ")",
                new MapSqlParameterSource("owner", owner == null ? null : owner.toString()),
                (rs, i) -> new Counts(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)));
    }

    private List<Recent> recent(UUID owner) {
        return jdbc.query(
                "select a.id, a.subject_id, c.email, a.type, a.occurred_at, a.actor_name, a.details::text as details"
                        + " from audience_activity a join contact c on c.id = a.subject_id"
                        + " where a.subject_type = 'CONTACT' and a.type in " + RECENT_TYPES
                        + " and c.deleted_at is null"
                        + " and (cast(:owner as uuid) is null or c.created_by = cast(:owner as uuid))"
                        + " order by a.occurred_at desc, a.id desc limit " + RECENT,
                new MapSqlParameterSource("owner", owner),
                (rs, i) -> new Recent(
                        rs.getObject("id", UUID.class),
                        rs.getObject("subject_id", UUID.class),
                        rs.getString("email"),
                        rs.getString("type"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("actor_name"),
                        details(rs.getString("details"))));
    }

    private Map<String, Object> details(String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(text, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (JsonProcessingException unreadable) {
            // an unreadable stored value shows the activity without details instead of failing the dashboard
            return Map.of();
        }
    }
}
