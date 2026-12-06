package com.mailpilot.platform.usage.application;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.UserType;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.error.Exceptions.QuotaExceededException;
import com.mailpilot.platform.plan.domain.PlanLimit;
import com.mailpilot.platform.plan.domain.PlanMetric;
import com.mailpilot.platform.subscription.domain.Subscription;
import com.mailpilot.platform.subscription.domain.SubscriptionRepository;
import com.mailpilot.platform.subscription.domain.SubscriptionStatus;
import com.mailpilot.platform.workspace.domain.WorkspaceRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Usage against plan limits (modules 5.6, 2.5) for the company bound to {@link TenantContext}.
 *
 * <p>Stock metrics (users, contacts, storage…) are current totals reported by the service that owns
 * the data. Per-cycle metrics (emails, API calls) grow per billing period through reservations:
 * reserve before bulk work, confirm what was used, release the rest. A reservation is checked
 * against {@code used + open reservations} under a row lock, so concurrent requests cannot together
 * exceed a HARD limit. A SOFT limit only warns.
 */
@Service
public class UsageService {

    private static final Logger log = LoggerFactory.getLogger(UsageService.class);

    static final String STOCK = "STOCK";
    static final Duration DEFAULT_TTL = Duration.ofHours(1);
    static final Duration MAX_TTL = Duration.ofHours(24);
    private static final Set<SubscriptionStatus> OPEN = EnumSet.of(
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.GRACE);

    private final SubscriptionRepository subscriptions;
    private final WorkspaceRepository workspaces;
    private final JdbcClient jdbc;
    private final Clock clock;

    private final TransactionTemplate separate;

    public UsageService(
            SubscriptionRepository subscriptions,
            WorkspaceRepository workspaces,
            JdbcClient jdbc,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.separate = new TransactionTemplate(txManager);
        this.separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.subscriptions = subscriptions;
        this.workspaces = workspaces;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record MetricUsage(
            String metric,
            Long limit,
            String enforcement,
            long used,
            long reserved,
            Long available,
            boolean perCycle,
            Instant cycleStart,
            Instant cycleEnd) {}

    public record Reservation(
            UUID id,
            String metric,
            long amount,
            Long confirmed,
            String status,
            String reference,
            Instant expiresAt,
            boolean overSoftLimit) {}

    // ---- read ----------------------------------------------------------------------------------------

    /** Every metric: plan limit (null = unlimited), used, open reservations, what is left. */
    @Transactional(readOnly = true)
    public List<MetricUsage> snapshot() {
        Optional<Subscription> open = subscriptions.findFirstByStatusIn(OPEN);
        Instant now = clock.instant();
        List<MetricUsage> out = new ArrayList<>();
        for (PlanMetric metric : PlanMetric.values()) {
            Optional<PlanLimit> limit = open.flatMap(s -> s.getPlan().limit(metric));
            String cycle = cycle(metric, open);
            long used = metric == PlanMetric.WORKSPACES ? workspaces.countByDeletedAtIsNull() : used(metric, cycle);
            long reserved = reserved(metric, cycle, now);
            Long max = limit.map(PlanLimit::getLimitValue).orElse(null);
            out.add(new MetricUsage(
                    metric.name(),
                    max,
                    limit.map(l -> l.getEnforcement().name()).orElse(null),
                    used,
                    reserved,
                    max == null ? null : Math.max(0, max - used - reserved),
                    metric.perCycle(),
                    metric.perCycle()
                            ? open.map(Subscription::getCurrentPeriodStart).orElse(null)
                            : null,
                    metric.perCycle()
                            ? open.map(Subscription::getCurrentPeriodEnd).orElse(null)
                            : null));
        }
        return out;
    }

    /**
     * Throws {@code QUOTA_EXCEEDED} when adding {@code adding} to a stock metric would pass its HARD
     * limit. For checks inside platform-service (other services check their own copy of the limits).
     */
    @Transactional(readOnly = true)
    public void checkStock(PlanMetric metric, long current, long adding) {
        hardLimit(metric).ifPresent(limit -> {
            if (current + adding > limit) {
                throw new QuotaExceededException(limitMessage(metric, limit));
            }
        });
    }

    // ---- stock reports -------------------------------------------------------------------------------

    /**
     * {@code UsageReported} from the service that owns the data. Unknown and per-cycle metrics are
     * logged and skipped: a newer sender must not block the event stream.
     */
    @Transactional
    public void reported(String metricName, long value) {
        PlanMetric metric;
        try {
            metric = PlanMetric.valueOf(metricName == null ? "" : metricName);
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring usage of unknown metric {}", metricName);
            return;
        }
        if (metric.perCycle()) {
            log.warn("Ignoring reported {}: per-cycle metrics are counted through reservations", metric);
            return;
        }
        report(metric, Math.max(0, value));
    }

    /** Sets the current total of a stock metric. */
    @Transactional
    public void report(PlanMetric metric, long value) {
        if (metric.perCycle()) {
            throw new IllegalArgumentException(metric + " is counted per cycle; use reservations");
        }
        if (value < 0) {
            throw new IllegalArgumentException("Usage cannot be negative");
        }
        jdbc.sql(
                        """
                INSERT INTO usage_counter (tenant_id, metric, cycle, used, updated_at) VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE used = VALUES(used), updated_at = VALUES(updated_at)""")
                .params(tenant(), metric.name(), STOCK, value, Timestamp.from(clock.instant()))
                .update();
    }

    // ---- reservations --------------------------------------------------------------------------------

    /** {@code metricName} as in {@link PlanMetric}; the API passes it through unparsed. */
    public Reservation reserve(String metricName, long amount, String reference, Duration ttl) {
        PlanMetric metric;
        try {
            metric = PlanMetric.valueOf(metricName == null ? "" : metricName.strip());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown metric: " + metricName);
        }
        requireService();
        if (amount < 1) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Reserve at least 1.");
        }
        String ref = requireReference(reference);
        Duration life = ttl == null ? DEFAULT_TTL : ttl;
        if (life.isNegative() || life.isZero() || life.compareTo(MAX_TTL) > 0) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Hold a reservation for up to 24 hours.");
        }
        String cycle = separate.execute(s -> cycle(
                metric,
                Optional.of(subscriptions
                        .findFirstByStatusIn(OPEN)
                        .orElseThrow(() -> new BusinessRuleException(
                                ErrorCodes.INVALID_STATE_TRANSITION, "The company has no active subscription.")))));
        // The counter row exists before the locking transaction starts, so that transaction locks one
        // existing row: no gap or insert-intention locks, which deadlock under concurrent reservations.
        separate.executeWithoutResult(s -> jdbc.sql(
                        """
                INSERT IGNORE INTO usage_counter (tenant_id, metric, cycle, used, updated_at) VALUES (?, ?, ?, 0, ?)""")
                .params(tenant(), metric.name(), cycle, Timestamp.from(clock.instant()))
                .update());
        return separate.execute(s -> reserveLocked(metric, cycle, amount, ref, life));
    }

    private Reservation reserveLocked(PlanMetric metric, String cycle, long amount, String ref, Duration life) {
        Instant now = clock.instant();
        byte[] tenant = tenant();
        // Serialises reservations of this company and metric. The reads after it are locking reads, so
        // they see the latest committed reservations, not a snapshot taken before the lock was granted.
        long used = jdbc.sql(
                        "SELECT used FROM usage_counter WHERE tenant_id = ? AND metric = ? AND cycle = ? FOR UPDATE")
                .params(tenant, metric.name(), cycle)
                .query(Long.class)
                .single();
        Optional<Reservation> existing = findLocked(ref);
        if (existing.isPresent()) {
            return existing.get(); // a retried call: same reservation
        }
        long reserved = reservedLocked(metric, cycle, now);
        Optional<PlanLimit> limit = subscriptions.findFirstByStatusIn(OPEN).flatMap(sub -> sub.getPlan()
                .limit(metric));
        boolean over =
                limit.isPresent() && used + reserved + amount > limit.get().getLimitValue();
        if (over && limit.get().getEnforcement() == PlanLimit.Enforcement.HARD) {
            long left = Math.max(0, limit.get().getLimitValue() - used - reserved);
            throw new QuotaExceededException(limitMessage(metric, limit.get().getLimitValue()) + " " + left
                    + " left in this " + (metric.perCycle() ? "billing period" : "plan") + ".");
        }
        UUID id = UuidV7.next();
        jdbc.sql(
                        """
                INSERT INTO usage_reservation (id, tenant_id, metric, cycle, amount, status, reference, expires_at, created_at)
                VALUES (?, ?, ?, ?, ?, 'RESERVED', ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(id),
                        tenant,
                        metric.name(),
                        cycle,
                        amount,
                        ref,
                        Timestamp.from(now.plus(life)),
                        Timestamp.from(now))
                .update();
        return new Reservation(id, metric.name(), amount, null, "RESERVED", ref, now.plus(life), over);
    }

    /** Records what was really used ({@code used <= amount}); the rest returns to the pool. */
    @Transactional
    public Reservation confirm(String reference, long used) {
        requireService();
        Row r = lock(requireReference(reference));
        if ("CONFIRMED".equals(r.status())) {
            if (r.confirmed() != used) {
                throw new BusinessRuleException(
                        ErrorCodes.INVALID_STATE_TRANSITION,
                        "This reservation was already confirmed with " + r.confirmed() + ".");
            }
            return r.view();
        }
        if ("RELEASED".equals(r.status())) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "This reservation was released.");
        }
        if (used < 0 || used > r.amount()) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Confirm between 0 and " + r.amount() + ".");
        }
        Instant now = clock.instant();
        // Work already done is counted even if the hold expired meanwhile.
        jdbc.sql(
                        "UPDATE usage_reservation SET status = 'CONFIRMED', confirmed = ?, settled_at = ? WHERE tenant_id = ? AND id = ?")
                .params(used, Timestamp.from(now), tenant(), UuidBytes.toBytes(r.id()))
                .update();
        if (PlanMetric.valueOf(r.metric()).perCycle() && used > 0) {
            jdbc.sql(
                            "UPDATE usage_counter SET used = used + ?, updated_at = ? WHERE tenant_id = ? AND metric = ? AND cycle = ?")
                    .params(used, Timestamp.from(now), tenant(), r.metric(), r.cycle())
                    .update();
        }
        return new Reservation(r.id(), r.metric(), r.amount(), used, "CONFIRMED", r.reference(), r.expiresAt(), false);
    }

    @Transactional
    public Reservation release(String reference) {
        requireService();
        Row r = lock(requireReference(reference));
        if (!"RESERVED".equals(r.status())) {
            return r.view();
        }
        jdbc.sql(
                        "UPDATE usage_reservation SET status = 'RELEASED', confirmed = 0, settled_at = ? WHERE tenant_id = ? AND id = ?")
                .params(Timestamp.from(clock.instant()), tenant(), UuidBytes.toBytes(r.id()))
                .update();
        return new Reservation(r.id(), r.metric(), r.amount(), 0L, "RELEASED", r.reference(), r.expiresAt(), false);
    }

    // ---- internals -----------------------------------------------------------------------------------

    private record Row(
            UUID id,
            String metric,
            String cycle,
            long amount,
            Long confirmed,
            String status,
            String reference,
            Instant expiresAt) {
        Reservation view() {
            return new Reservation(id, metric, amount, confirmed, status, reference, expiresAt, false);
        }
    }

    private Optional<Reservation> findLocked(String reference) {
        return jdbc.sql(
                        """
                SELECT id, metric, cycle, amount, confirmed, status, reference, expires_at
                FROM usage_reservation WHERE tenant_id = ? AND reference = ? FOR SHARE""")
                .params(tenant(), reference)
                .query((rs, i) -> row(rs).view())
                .optional();
    }

    private Row lock(String reference) {
        return jdbc.sql(
                        """
                SELECT id, metric, cycle, amount, confirmed, status, reference, expires_at
                FROM usage_reservation WHERE tenant_id = ? AND reference = ? FOR UPDATE""")
                .params(tenant(), reference)
                .query((rs, i) -> row(rs))
                .optional()
                .orElseThrow(() -> new NotFoundException("Reservation not found."));
    }

    private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        long confirmed = rs.getLong(5);
        return new Row(
                UuidBytes.fromBytes(rs.getBytes(1)),
                rs.getString(2),
                rs.getString(3),
                rs.getLong(4),
                rs.wasNull() ? null : confirmed,
                rs.getString(6),
                rs.getString(7),
                rs.getTimestamp(8).toInstant());
    }

    private long used(PlanMetric metric, String cycle) {
        return jdbc.sql("SELECT used FROM usage_counter WHERE tenant_id = ? AND metric = ? AND cycle = ?")
                .params(tenant(), metric.name(), cycle)
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    private long reservedLocked(PlanMetric metric, String cycle, Instant now) {
        return jdbc.sql(
                        """
                SELECT COALESCE(SUM(amount), 0) FROM usage_reservation
                WHERE tenant_id = ? AND metric = ? AND cycle = ? AND status = 'RESERVED' AND expires_at > ?
                FOR SHARE""")
                .params(tenant(), metric.name(), cycle, Timestamp.from(now))
                .query(Long.class)
                .single();
    }

    private long reserved(PlanMetric metric, String cycle, Instant now) {
        return jdbc.sql(
                        """
                SELECT COALESCE(SUM(amount), 0) FROM usage_reservation
                WHERE tenant_id = ? AND metric = ? AND cycle = ? AND status = 'RESERVED' AND expires_at > ?""")
                .params(tenant(), metric.name(), cycle, Timestamp.from(now))
                .query(Long.class)
                .single();
    }

    private Optional<Long> hardLimit(PlanMetric metric) {
        return subscriptions
                .findFirstByStatusIn(OPEN)
                .flatMap(s -> s.getPlan().limit(metric))
                .filter(l -> l.getEnforcement() == PlanLimit.Enforcement.HARD)
                .map(PlanLimit::getLimitValue);
    }

    /** STOCK, or the start date (UTC) of the current billing period. */
    static String cycle(PlanMetric metric, Optional<Subscription> open) {
        if (!metric.perCycle()) {
            return STOCK;
        }
        return open.map(s -> s.getCurrentPeriodStart()
                        .atOffset(ZoneOffset.UTC)
                        .toLocalDate()
                        .toString())
                .orElse(STOCK);
    }

    static String limitMessage(PlanMetric metric, long limit) {
        String what =
                switch (metric) {
                    case CONTACTS -> limit + " contacts";
                    case EMAILS_PER_CYCLE -> limit + " emails per billing period";
                    case USERS -> limit + " users";
                    case WORKSPACES -> limit + " workspace" + (limit == 1 ? "" : "s");
                    case STORAGE_BYTES -> (limit / (1024 * 1024)) + " MB of storage";
                    case API_CALLS -> limit + " API calls per billing period";
                    case AUTOMATIONS -> limit + " automations";
                    case DOMAINS -> limit + " sending domain" + (limit == 1 ? "" : "s");
                };
        return "Your plan allows " + what + ".";
    }

    /** Reservations are made by MailPilot services doing work for the company, never by people. */
    private static void requireService() {
        if (MailPilotSecurity.currentUser().userType() != UserType.SERVICE) {
            throw new PermissionDeniedException(ErrorCodes.PERMISSION_DENIED, "Only MailPilot services reserve usage.");
        }
    }

    private static String requireReference(String reference) {
        if (reference == null || reference.isBlank() || reference.length() > 100) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Give a reference of up to 100 characters.");
        }
        return reference.strip();
    }

    private static byte[] tenant() {
        return UuidBytes.toBytes(TenantContext.requireTenantId());
    }
}
