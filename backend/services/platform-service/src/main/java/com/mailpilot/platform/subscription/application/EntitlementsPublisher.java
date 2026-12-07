package com.mailpilot.platform.subscription.application;

import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.tenant.guard.SqlTenantGuard;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.platform.PlatformEvents;
import com.mailpilot.platform.plan.domain.Plan;
import com.mailpilot.platform.plan.domain.PlanLimit;
import com.mailpilot.platform.plan.domain.PlanRepository;
import com.mailpilot.platform.subscription.domain.Subscription;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Announces what a company may use ({@code EntitlementsChanged}, module 5.6) so other services can
 * enforce their own limits and put plan features into tokens. Joins the caller's transaction.
 */
@Service
public class EntitlementsPublisher {

    private final OutboxEventPublisher events;
    private final JdbcClient jdbc;
    private final PlanRepository plans;

    public EntitlementsPublisher(OutboxEventPublisher events, JdbcClient jdbc, PlanRepository plans) {
        this.events = events;
        this.jdbc = jdbc;
        this.plans = plans;
    }

    /**
     * Announces the current plan of every company whose plan was never announced (companies created
     * before plan announcements existed). Consumers overwrite their copy, so a repeat is harmless.
     */
    @Transactional
    public int publishUnannounced() {
        record Open(UUID tenantId, UUID planId, String status, Instant start, Instant end) {}
        List<Open> open;
        try (SqlTenantGuard.Scope ignored =
                SqlTenantGuard.platformScope("startup: announce plans that were never announced")) {
            open = jdbc.sql(
                            """
                    SELECT s.tenant_id, s.plan_id, s.status, s.current_period_start, s.current_period_end
                    FROM subscription s
                    WHERE s.open_key = 1 AND NOT EXISTS (
                        SELECT 1 FROM outbox_event o WHERE o.tenant_id = s.tenant_id AND o.event_type = ?)""")
                    .param(PlatformEvents.ENTITLEMENTS_CHANGED)
                    .query((rs, i) -> new Open(
                            UuidBytes.fromBytes(rs.getBytes(1)),
                            UuidBytes.fromBytes(rs.getBytes(2)),
                            rs.getString(3),
                            instant(rs.getTimestamp(4)),
                            instant(rs.getTimestamp(5))))
                    .list();
        }
        for (Open o : open) {
            Plan plan = plans.findById(o.planId()).orElseThrow();
            try (TenantContext.Scope ignored = TenantContext.bind(o.tenantId(), null, null)) {
                events.publish(
                        PlatformEvents.ENTITLEMENTS_CHANGED,
                        1,
                        "Tenant",
                        o.tenantId(),
                        payload(o.tenantId(), plan, o.status(), o.start(), o.end()));
            }
        }
        return open.size();
    }

    /** For the company bound to {@link TenantContext}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(Subscription s) {
        UUID tenantId = TenantContext.requireTenantId();
        events.publish(
                PlatformEvents.ENTITLEMENTS_CHANGED,
                1,
                "Tenant",
                tenantId,
                payload(
                        tenantId,
                        s.getPlan(),
                        s.getStatus().name(),
                        s.getCurrentPeriodStart(),
                        s.getCurrentPeriodEnd()));
    }

    /**
     * After an operator edits a plan: one event per company currently on it, each in that company's
     * context. Runs inside the plan update's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int publishForPlan(Plan plan) {
        record Holder(UUID tenantId, String status, Instant start, Instant end) {}
        List<Holder> holders;
        try (SqlTenantGuard.Scope ignored =
                SqlTenantGuard.platformScope("plan changed: notify companies on the plan")) {
            holders = jdbc.sql(
                            """
                    SELECT tenant_id, status, current_period_start, current_period_end
                    FROM subscription WHERE plan_id = ? AND open_key = 1""")
                    .param(UuidBytes.toBytes(plan.getId()))
                    .query((rs, i) -> new Holder(
                            UuidBytes.fromBytes(rs.getBytes(1)),
                            rs.getString(2),
                            instant(rs.getTimestamp(3)),
                            instant(rs.getTimestamp(4))))
                    .list();
        }
        UUID actor = TenantContext.actorId().orElse(null);
        for (Holder h : holders) {
            try (TenantContext.Scope ignored = TenantContext.bind(h.tenantId(), null, actor)) {
                events.publish(
                        PlatformEvents.ENTITLEMENTS_CHANGED,
                        1,
                        "Tenant",
                        h.tenantId(),
                        payload(h.tenantId(), plan, h.status(), h.start(), h.end()));
            }
        }
        return holders.size();
    }

    static Map<String, Object> payload(UUID tenantId, Plan plan, String status, Instant start, Instant end) {
        Map<String, Object> limits = new LinkedHashMap<>();
        plan.getLimits().stream()
                .sorted(java.util.Comparator.comparing(PlanLimit::getMetric))
                .forEach(l -> limits.put(
                        l.getMetric().name(),
                        Map.of(
                                "limit",
                                l.getLimitValue(),
                                "enforcement",
                                l.getEnforcement().name())));
        List<String> features = plan.getFeatures().entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenantId", tenantId.toString());
        payload.put("planCode", plan.getCode());
        payload.put("status", status);
        payload.put("currentPeriodStart", start == null ? null : start.toString());
        payload.put("currentPeriodEnd", end == null ? null : end.toString());
        payload.put("limits", limits);
        payload.put("features", features);
        return payload;
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
