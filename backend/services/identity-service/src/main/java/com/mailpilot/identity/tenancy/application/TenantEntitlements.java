package com.mailpilot.identity.tenancy.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.Exceptions.QuotaExceededException;
import com.mailpilot.identity.IdentityEvents;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Identity's copy of each company's plan (module 5.6, from platform-service {@code
 * EntitlementsChanged}): enforces the USERS limit and supplies the {@code plan} and {@code features}
 * token claims. Identity owns the user count and reports it back as {@code UsageReported}.
 */
@Service
public class TenantEntitlements {

    public static final String USERS = "USERS";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final OutboxEventPublisher events;
    private final Clock clock;

    public TenantEntitlements(JdbcClient jdbc, ObjectMapper json, OutboxEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
        this.clock = clock;
    }

    public record Limit(long limit, String enforcement) {
        boolean hard() {
            return "HARD".equals(enforcement);
        }
    }

    public record Entitlements(String planCode, String status, Map<String, Limit> limits, List<String> features) {}

    /** {@code EntitlementsChanged}: replace the copy. Events may repeat; the last one wins. */
    @Transactional
    public void apply(UUID tenantId, JsonNode payload) {
        if (tenantId == null || !tenantId.equals(TenantContext.tenantId().orElse(null))) {
            throw new IllegalStateException("Tenant events must carry their tenant id");
        }
        String plan = payload.path("planCode").asText(null);
        String status = payload.path("status").asText(null);
        if (plan == null || status == null) {
            throw new IllegalArgumentException("EntitlementsChanged without plan or status");
        }
        JsonNode limits = payload.path("limits").isObject() ? payload.get("limits") : json.createObjectNode();
        JsonNode features = payload.path("features").isArray() ? payload.get("features") : json.createArrayNode();
        String end = payload.path("currentPeriodEnd").asText(null);
        jdbc.sql(
                        """
                INSERT INTO tenant_entitlement
                    (tenant_id, plan_code, status, period_end, limits_json, features_json, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE plan_code = VALUES(plan_code), status = VALUES(status),
                    period_end = VALUES(period_end), limits_json = VALUES(limits_json),
                    features_json = VALUES(features_json), updated_at = VALUES(updated_at)""")
                .params(
                        UuidBytes.toBytes(tenantId),
                        plan,
                        status,
                        end == null ? null : Timestamp.from(Instant.parse(end)),
                        write(limits),
                        write(features),
                        Timestamp.from(clock.instant()))
                .update();
    }

    /** Empty until platform-service has announced the company's plan. */
    @Transactional(readOnly = true)
    public Optional<Entitlements> of(UUID tenantId) {
        if (tenantId == null) {
            return Optional.empty();
        }
        return jdbc.sql(
                        """
                SELECT plan_code, status, limits_json, features_json FROM tenant_entitlement WHERE tenant_id = ?""")
                .param(UuidBytes.toBytes(tenantId))
                .query((rs, i) -> new Entitlements(
                        rs.getString(1), rs.getString(2), limits(rs.getString(3)), features(rs.getString(4))))
                .optional();
    }

    /** People who count against the plan: everyone not deactivated (invited people included). */
    @Transactional(readOnly = true)
    public long countUsers(UUID tenantId) {
        return jdbc.sql(
                        """
                SELECT COUNT(*) FROM user_account
                WHERE tenant_id = ? AND deleted_at IS NULL AND status <> 'DISABLED'""")
                .param(UuidBytes.toBytes(tenantId))
                .query(Long.class)
                .single();
    }

    /** Throws {@code QUOTA_EXCEEDED} if {@code adding} more people would pass a HARD users limit. */
    @Transactional(readOnly = true)
    public void requireRoomForUsers(UUID tenantId, int adding) {
        Optional<Limit> limit = of(tenantId).map(e -> e.limits().get(USERS)).filter(Limit::hard);
        if (limit.isEmpty()) {
            return;
        }
        long max = limit.get().limit();
        if (countUsers(tenantId) + adding > max) {
            throw new QuotaExceededException("Your plan allows " + max + " user" + (max == 1 ? "" : "s")
                    + ". Upgrade the plan or deactivate someone first.");
        }
    }

    /** Tells platform-service the new number of people. Runs in the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reportUsers(UUID tenantId) {
        events.publish(
                IdentityEvents.USAGE_REPORTED,
                1,
                "Tenant",
                tenantId,
                Map.of("metric", USERS, "value", countUsers(tenantId)));
    }

    private Map<String, Limit> limits(String raw) {
        try {
            Map<String, Limit> out = new java.util.LinkedHashMap<>();
            json.readTree(raw)
                    .fields()
                    .forEachRemaining(f -> out.put(
                            f.getKey(),
                            new Limit(
                                    f.getValue().path("limit").asLong(),
                                    f.getValue().path("enforcement").asText("HARD"))));
            return out;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unreadable stored limits", e);
        }
    }

    private List<String> features(String raw) {
        try {
            List<String> out = new ArrayList<>();
            json.readTree(raw).forEach(n -> out.add(n.asText()));
            return List.copyOf(out);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unreadable stored features", e);
        }
    }

    private String write(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
