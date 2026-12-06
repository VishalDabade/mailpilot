package com.mailpilot.platform.admin.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.tenant.guard.SqlTenantGuard;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.platform.PlatformEvents;
import com.mailpilot.platform.plan.domain.Plan;
import com.mailpilot.platform.plan.domain.PlanRepository;
import com.mailpilot.platform.subscription.application.EntitlementsPublisher;
import com.mailpilot.platform.subscription.domain.Subscription;
import com.mailpilot.platform.subscription.domain.SubscriptionRepository;
import com.mailpilot.platform.subscription.domain.SubscriptionStatus;
import com.mailpilot.platform.tenant.domain.Tenant;
import com.mailpilot.platform.tenant.domain.TenantRepository;
import com.mailpilot.platform.tenant.domain.TenantStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Companies seen from the platform console (module 1.2). Platform operators have no tenant of their
 * own: cross-company lists run in an audited platform scope, and every change to one company runs
 * bound to that company, so its events and audit records belong to it.
 */
@Service
public class TenantAdministration {

    static final Set<SubscriptionStatus> OPEN = EnumSet.of(
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.GRACE);
    private static final int MAX_TRIAL_DAYS = 90;

    private final TenantRepository tenants;
    private final SubscriptionRepository subscriptions;
    private final PlanRepository plans;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final EntitlementsPublisher entitlements;

    public TenantAdministration(
            TenantRepository tenants,
            SubscriptionRepository subscriptions,
            PlanRepository plans,
            OutboxEventPublisher events,
            AuditRecorder audit,
            JdbcClient jdbc,
            TransactionTemplate tx,
            Clock clock,
            EntitlementsPublisher entitlements) {
        this.entitlements = entitlements;
        this.tenants = tenants;
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.events = events;
        this.audit = audit;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    public record TenantRow(
            UUID id,
            String code,
            String name,
            String status,
            String planName,
            String subscriptionStatus,
            Instant trialEndsAt,
            Instant createdAt) {}

    public record SubscriptionInfo(
            UUID planId,
            String planCode,
            String planName,
            String status,
            Instant currentPeriodStart,
            Instant currentPeriodEnd) {}

    public record HistoryRow(String event, String fromPlan, String toPlan, Instant occurredAt, UUID actor) {}

    public record TenantDetail(
            UUID id,
            String code,
            String name,
            String status,
            String statusReason,
            Instant statusChangedAt,
            boolean probation,
            String riskLevel,
            Instant trialEndsAt,
            Instant createdAt,
            String legalName,
            String website,
            String taxId,
            int workspaces,
            SubscriptionInfo subscription,
            List<HistoryRow> history,
            Long version) {}

    // ---- read ----------------------------------------------------------------------------------------

    public Page<TenantRow> list(String search, String status, Pageable page) {
        String like =
                search == null || search.isBlank() ? null : "%" + search.strip().toLowerCase(Locale.ROOT) + "%";
        String statusFilter = status == null || status.isBlank()
                ? null
                : TenantStatus.valueOf(status).name();
        String where = " WHERE (? IS NULL OR t.status = ?) AND (? IS NULL OR LOWER(t.name) LIKE ? OR t.code LIKE ?)";
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("platform console: company list")) {
            long total = jdbc.sql("SELECT COUNT(*) FROM tenant t" + where)
                    .params(statusFilter, statusFilter, like, like, like)
                    .query(Long.class)
                    .single();
            List<TenantRow> rows = jdbc.sql(
                            """
                    SELECT t.id, t.code, t.name, t.status, p.name, s.status, t.trial_ends_at, t.created_at
                    FROM tenant t
                    LEFT JOIN subscription s ON s.tenant_id = t.id AND s.open_key = 1
                    LEFT JOIN plan p ON p.id = s.plan_id"""
                                    + where + " ORDER BY t.created_at DESC LIMIT ? OFFSET ?")
                    .params(statusFilter, statusFilter, like, like, like, page.getPageSize(), page.getOffset())
                    .query((rs, i) -> new TenantRow(
                            UuidBytes.fromBytes(rs.getBytes(1)),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            instant(rs.getTimestamp(7)),
                            instant(rs.getTimestamp(8))))
                    .list();
            return new PageImpl<>(rows, page, total);
        }
    }

    public TenantDetail get(UUID id) {
        return inTenant(id, () -> detail(tenant(id)));
    }

    // ---- lifecycle -----------------------------------------------------------------------------------

    public TenantDetail suspend(UUID id, String reason) {
        String why = requireReason(reason);
        return inTenant(id, () -> {
            Tenant t = tenant(id);
            if (t.getStatus() == TenantStatus.CLOSED) {
                throw new BusinessRuleException(
                        ErrorCodes.INVALID_STATE_TRANSITION, "A closed company cannot be suspended.");
            }
            if (t.getStatus() == TenantStatus.SUSPENDED) {
                return detail(t);
            }
            t.suspend(why, clock.instant());
            return statusChanged(t, "platform.tenant.suspended", why);
        });
    }

    public TenantDetail reactivate(UUID id) {
        return inTenant(id, () -> {
            Tenant t = tenant(id);
            if (t.getStatus() != TenantStatus.SUSPENDED) {
                throw new BusinessRuleException(
                        ErrorCodes.INVALID_STATE_TRANSITION, "Only a suspended company can be reactivated.");
            }
            boolean onTrial = openSubscription()
                    .map(s -> s.getStatus() == SubscriptionStatus.TRIALING)
                    .orElse(false);
            t.reactivate(onTrial, clock.instant());
            return statusChanged(t, "platform.tenant.reactivated", null);
        });
    }

    /** Deactivates the company for good; its people can no longer sign in. */
    public TenantDetail close(UUID id, String reason) {
        String why = requireReason(reason);
        return inTenant(id, () -> {
            Tenant t = tenant(id);
            if (t.getStatus() == TenantStatus.CLOSED) {
                return detail(t);
            }
            t.close(why, clock.instant());
            return statusChanged(t, "platform.tenant.closed", why);
        });
    }

    // ---- subscription --------------------------------------------------------------------------------

    /** Moves the company to another active plan, starting a new period now (payments: Billing track). */
    public TenantDetail changePlan(UUID id, UUID planId) {
        return inTenant(id, () -> {
            Tenant t = tenant(id);
            requireNotClosed(t);
            Plan to = plans.findById(planId)
                    .filter(p -> Plan.ACTIVE.equals(p.getStatus()))
                    .orElseThrow(() -> new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Choose an active plan."));
            Subscription s = openSubscription()
                    .orElseThrow(() -> new BusinessRuleException(
                            ErrorCodes.INVALID_STATE_TRANSITION, "The company has no open subscription."));
            Plan from = s.getPlan();
            if (from.getId().equals(to.getId())) {
                return detail(t);
            }
            Instant now = clock.instant();
            Instant end = periodEnd(to, now);
            s.changePlan(to, now, end);
            if (Plan.TRIAL.equals(to.getTier())) {
                t.extendTrial(end);
            } else {
                t.startPaid();
            }
            history(s, "PLAN_CHANGED", from, to);
            audit.record(
                    "platform.subscription.plan_changed",
                    "Tenant",
                    id,
                    Map.of("from", from.getCode(), "to", to.getCode()));
            subscriptionChanged(s, "PLAN_CHANGED");
            return detail(t);
        });
    }

    public TenantDetail extendTrial(UUID id, int days) {
        if (days < 1 || days > MAX_TRIAL_DAYS) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Extend by 1 to " + MAX_TRIAL_DAYS + " days.");
        }
        return inTenant(id, () -> {
            Tenant t = tenant(id);
            requireNotClosed(t);
            Subscription s = openSubscription()
                    .filter(x -> x.getStatus() == SubscriptionStatus.TRIALING)
                    .orElseThrow(() -> new BusinessRuleException(
                            ErrorCodes.INVALID_STATE_TRANSITION, "The company is not on a trial."));
            Instant base = s.getCurrentPeriodEnd().isAfter(clock.instant()) ? s.getCurrentPeriodEnd() : clock.instant();
            Instant until = base.plus(days, ChronoUnit.DAYS);
            s.extendTo(until);
            t.extendTrial(until);
            history(s, "TRIAL_EXTENDED", s.getPlan(), s.getPlan());
            audit.record(
                    "platform.subscription.trial_extended",
                    "Tenant",
                    id,
                    Map.of("days", days, "until", until.toString()));
            subscriptionChanged(s, "TRIAL_EXTENDED");
            return detail(t);
        });
    }

    // ---- internals -----------------------------------------------------------------------------------

    /** Runs bound to the company (Hibernate tenant filter, events, audit), in one transaction. */
    private <T> T inTenant(UUID tenantId, Supplier<T> work) {
        UUID actor = MailPilotSecurity.currentUser().userId();
        try (TenantContext.Scope ignored = TenantContext.bind(tenantId, null, actor)) {
            return tx.execute(status -> work.get());
        }
    }

    private Tenant tenant(UUID id) {
        return tenants.findById(id).orElseThrow(() -> new NotFoundException("Company not found."));
    }

    private Optional<Subscription> openSubscription() {
        return subscriptions.findFirstByStatusIn(OPEN);
    }

    private TenantDetail statusChanged(Tenant t, String action, String reason) {
        tenants.flush();
        Map<String, Object> changes = new HashMap<>();
        changes.put("status", t.getStatus().name());
        if (reason != null) {
            changes.put("reason", reason);
        }
        audit.record(action, "Tenant", t.getId(), changes);
        Map<String, Object> payload = new HashMap<>(changes);
        payload.put("tenantId", t.getId().toString());
        payload.put("code", t.getCode());
        events.publish(PlatformEvents.TENANT_STATUS_CHANGED, 1, "Tenant", t.getId(), payload);
        return detail(t);
    }

    private void subscriptionChanged(Subscription s, String change) {
        subscriptions.flush();
        events.publish(
                PlatformEvents.SUBSCRIPTION_CHANGED,
                1,
                "Subscription",
                s.getId(),
                Map.of(
                        "tenantId", TenantContext.requireTenantId().toString(),
                        "planCode", s.getPlan().getCode(),
                        "status", s.getStatus().name(),
                        "currentPeriodEnd", s.getCurrentPeriodEnd().toString(),
                        "change", change));
        entitlements.publish(s);
    }

    private void history(Subscription s, String event, Plan from, Plan to) {
        jdbc.sql(
                        """
                INSERT INTO subscription_history (id, tenant_id, subscription_id, event, from_plan_id, to_plan_id, occurred_at, actor)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        UuidBytes.toBytes(TenantContext.requireTenantId()),
                        UuidBytes.toBytes(s.getId()),
                        event,
                        from == null ? null : UuidBytes.toBytes(from.getId()),
                        to == null ? null : UuidBytes.toBytes(to.getId()),
                        Timestamp.from(clock.instant()),
                        TenantContext.actorId().map(UuidBytes::toBytes).orElse(null))
                .update();
    }

    private TenantDetail detail(Tenant t) {
        UUID tenantId = t.getId();
        byte[] tid = UuidBytes.toBytes(tenantId);
        record Profile(String legalName, String website, String taxId) {}
        Profile profile = jdbc.sql("SELECT legal_name, website, tax_id FROM organization_profile WHERE tenant_id = ?")
                .param(tid)
                .query((rs, i) -> new Profile(rs.getString(1), rs.getString(2), rs.getString(3)))
                .optional()
                .orElse(new Profile(null, null, null));
        int workspaces = jdbc.sql("SELECT COUNT(*) FROM workspace WHERE tenant_id = ? AND deleted_at IS NULL")
                .param(tid)
                .query(Integer.class)
                .single();
        SubscriptionInfo subscription = openSubscription()
                .map(s -> new SubscriptionInfo(
                        s.getPlan().getId(),
                        s.getPlan().getCode(),
                        s.getPlan().getName(),
                        s.getStatus().name(),
                        s.getCurrentPeriodStart(),
                        s.getCurrentPeriodEnd()))
                .orElse(null);
        List<HistoryRow> history = new ArrayList<>(jdbc.sql(
                        """
                SELECT h.event, fp.name, tp.name, h.occurred_at, h.actor FROM subscription_history h
                LEFT JOIN plan fp ON fp.id = h.from_plan_id
                LEFT JOIN plan tp ON tp.id = h.to_plan_id
                WHERE h.tenant_id = ? ORDER BY h.occurred_at DESC LIMIT 50""")
                .param(tid)
                .query((rs, i) -> new HistoryRow(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        instant(rs.getTimestamp(4)),
                        rs.getBytes(5) == null ? null : UuidBytes.fromBytes(rs.getBytes(5))))
                .list());
        return new TenantDetail(
                tenantId,
                t.getCode(),
                t.getName(),
                t.getStatus().name(),
                t.getStatusReason(),
                t.getStatusChangedAt(),
                t.isProbation(),
                t.getRiskLevel(),
                t.getTrialEndsAt(),
                t.getCreatedAt(),
                profile.legalName(),
                profile.website(),
                profile.taxId(),
                workspaces,
                subscription,
                history,
                t.getVersion());
    }

    static Instant periodEnd(Plan plan, Instant now) {
        if (Plan.TRIAL.equals(plan.getTier())) {
            int days = plan.getTrialLengthDays() == null ? 14 : plan.getTrialLengthDays();
            return now.plus(days, ChronoUnit.DAYS);
        }
        var start = now.atOffset(ZoneOffset.UTC);
        return ("YEARLY".equals(plan.getBillingInterval()) ? start.plusYears(1) : start.plusMonths(1)).toInstant();
    }

    private static void requireNotClosed(Tenant t) {
        if (t.getStatus() == TenantStatus.CLOSED) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "The company is closed.");
        }
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException(
                    ErrorCodes.VALIDATION_FAILED, "Give a reason; the company and the audit log see it.");
        }
        if (reason.length() > 500) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Use at most 500 characters.");
        }
        return reason.strip();
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
