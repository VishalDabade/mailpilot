package com.mailpilot.audience.recipient.application;

import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.group.application.GroupService;
import com.mailpilot.audience.list.application.ListService;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The numbers of one group or list (module.md 6, "Group Analytics"): its contacts by status, who would
 * receive, where its contacts came from, and how it grew. Email rates come with campaign analytics (T-03).
 */
@Service
public class OverviewService {

    /** The periods offered: 30 and 90 days by day, a year by week. */
    public static final Set<Integer> PERIODS = Set.of(30, 90, 365);

    private static final Set<String> ADDED = Set.of("CONTACTS_ADDED", "CONTACTS_MOVED_IN", "CREATED");
    private static final Set<String> REMOVED = Set.of("CONTACTS_REMOVED", "CONTACTS_MOVED_OUT");

    private final JdbcTemplate jdbc;
    private final ListService lists;
    private final GroupService groups;
    private final Clock clock;

    public OverviewService(JdbcTemplate jdbc, ListService lists, GroupService groups, Clock clock) {
        this.jdbc = jdbc;
        this.lists = lists;
        this.groups = groups;
        this.clock = clock;
    }

    /**
     * @param total live contacts
     * @param eligible of those, subscribed: who would receive (when the group is active)
     * @param byStatus live contacts per status, every status present
     * @param bySource live contacts per way they were added
     * @param growth contacts added and taken out per day (30 or 90 days) or week (a year), oldest first
     */
    public record Overview(
            long total,
            long eligible,
            Map<String, Long> byStatus,
            Map<String, Long> bySource,
            int days,
            String bucket,
            long added,
            long removed,
            List<Growth> growth) {}

    /** One day or week; {@code start} is its first day (UTC). */
    public record Growth(LocalDate start, long added, long removed) {}

    @Transactional(readOnly = true)
    public Overview group(UUID id, int days) {
        groups.get(id);
        return overview("group_member", "group_id", "GROUP", id, days);
    }

    @Transactional(readOnly = true)
    public Overview list(UUID id, int days) {
        lists.get(id);
        return overview("list_member", "list_id", "LIST", id, days);
    }

    private Overview overview(String table, String column, String subject, UUID id, int days) {
        if (!PERIODS.contains(days)) {
            throw new BadRequestException("INVALID_PERIOD", "Choose 30, 90 or 365 days");
        }
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (ContactStatus s : ContactStatus.values()) {
            byStatus.put(s.name(), 0L);
        }
        String live = " from " + table + " m join contact c on c.id = m.contact_id and c.deleted_at is null"
                + " where m." + column + " = ?";
        jdbc.query(
                "select c.status, count(*)" + live + " group by c.status",
                rs -> {
                    byStatus.put(rs.getString(1), rs.getLong(2));
                },
                id);
        Map<String, Long> bySource = new LinkedHashMap<>();
        jdbc.query(
                "select m.source, count(*)" + live + " group by m.source order by 2 desc",
                rs -> {
                    bySource.put(rs.getString(1), rs.getLong(2));
                },
                id);
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();

        boolean weekly = days > 90;
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate first = weekly
                ? today.minusDays(days - 1L).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                : today.minusDays(days - 1L);
        Map<LocalDate, long[]> sums = new HashMap<>();
        jdbc.query(
                "select cast(date_trunc(?, occurred_at at time zone 'UTC') as date) as bucket, type,"
                        + " sum(coalesce((details->>'count')::bigint, 0))"
                        + " from audience_activity where subject_type = ? and subject_id = ? and occurred_at >= ?"
                        + " and type in ('CONTACTS_ADDED', 'CONTACTS_MOVED_IN', 'CREATED', 'CONTACTS_REMOVED',"
                        + " 'CONTACTS_MOVED_OUT') group by 1, 2",
                rs -> {
                    LocalDate bucket = rs.getObject(1, Date.class).toLocalDate();
                    long[] sum = sums.computeIfAbsent(bucket, b -> new long[2]);
                    String type = rs.getString(2);
                    if (ADDED.contains(type)) {
                        sum[0] += rs.getLong(3);
                    } else if (REMOVED.contains(type)) {
                        sum[1] += rs.getLong(3);
                    }
                },
                weekly ? "week" : "day",
                subject,
                id,
                Timestamp.from(first.atStartOfDay(ZoneOffset.UTC).toInstant()));
        List<Growth> growth = new ArrayList<>();
        long added = 0;
        long removed = 0;
        for (LocalDate d = first; !d.isAfter(today); d = d.plusDays(weekly ? 7 : 1)) {
            long[] sum = sums.getOrDefault(d, new long[2]);
            growth.add(new Growth(d, sum[0], sum[1]));
            added += sum[0];
            removed += sum[1];
        }
        return new Overview(
                total,
                byStatus.get(ContactStatus.SUBSCRIBED.name()),
                byStatus,
                bySource,
                days,
                weekly ? "WEEK" : "DAY",
                added,
                removed,
                growth);
    }
}
