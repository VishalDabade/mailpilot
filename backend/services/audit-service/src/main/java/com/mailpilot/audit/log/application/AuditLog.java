package com.mailpilot.audit.log.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audit.log.domain.AuditCategory;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.tenant.guard.SqlTenantGuard;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The audit log (module 36.2): stores {@code AuditableActionPerformed} events once each and searches
 * them. Companies see only their own records, and see MailPilot staff only as "MailPilot staff";
 * platform staff see every record.
 */
@Service
public class AuditLog {

    private static final Logger log = LoggerFactory.getLogger(AuditLog.class);
    private static final Pattern ACTION_FILTER = Pattern.compile("[a-z0-9_.]{1,100}");
    private static final Pattern ENTITY_TYPE = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,99}");
    public static final String STAFF = "MailPilot staff";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public AuditLog(JdbcClient jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    public record Entry(
            UUID id,
            Instant occurredAt,
            String action,
            String category,
            String entityType,
            UUID entityId,
            UUID actorId,
            String actorType,
            String actorName,
            String ip,
            String userAgent,
            JsonNode changes,
            UUID tenantId,
            UUID workspaceId,
            String traceId) {}

    /** Search filters; all optional. {@code action} matches as a prefix ({@code identity.user}). */
    public record Filter(
            String category, String action, UUID actorId, String entityType, UUID entityId, Instant from, Instant to) {}

    /** Platform console only: which company, or platform-wide actions only. */
    public record Scope(UUID tenantId, boolean platformOnly) {}

    // ---- ingestion -----------------------------------------------------------------------------------

    /** Stores the event once (the event id is the key). Malformed events are logged and skipped. */
    @Transactional
    public boolean store(EventEnvelope e) {
        JsonNode p = e.payload();
        String action = text(p, "action");
        if (action == null || action.length() > 100) {
            log.warn("Skipping audit event {} without a usable action", e.eventId());
            return false;
        }
        String changes;
        try {
            changes = json.writeValueAsString(
                    p.has("changes") && p.get("changes").isObject() ? p.get("changes") : json.createObjectNode());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
        int rows = jdbc.sql(
                        """
                INSERT IGNORE INTO audit_event (id, tenant_id, workspace_id, actor_id, actor_type, actor_name, action,
                    category, entity_type, entity_id, changes, ip, user_agent, trace_id, occurred_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(e.eventId()),
                        bytes(e.tenantId()),
                        bytes(e.workspaceId()),
                        bytes(e.actor()),
                        Optional.ofNullable(text(p, "actorType")).orElse("SYSTEM"),
                        cut(text(p, "actorName"), 200),
                        action,
                        AuditCategory.of(action).name(),
                        cut(text(p, "entityType"), 100),
                        bytes(uuid(text(p, "entityId"))),
                        changes,
                        cut(text(p, "ip"), 45),
                        cut(text(p, "userAgent"), 300),
                        cut(e.traceId(), 64),
                        Timestamp.from(e.occurredAt() == null ? clock.instant() : e.occurredAt()),
                        Timestamp.from(clock.instant()))
                .update();
        return rows == 1;
    }

    // ---- company view --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<Entry> searchOwn(Filter filter, Pageable page) {
        UUID tenant = TenantContext.requireTenantId();
        Query q = query(filter);
        q.where.add(0, "tenant_id = ?");
        q.params.add(0, UuidBytes.toBytes(tenant));
        return run(q, page).map(AuditLog::forCompany);
    }

    @Transactional(readOnly = true)
    public Entry getOwn(UUID id) {
        UUID tenant = TenantContext.requireTenantId();
        return jdbc.sql(SELECT + " WHERE tenant_id = ? AND id = ?")
                .params(UuidBytes.toBytes(tenant), UuidBytes.toBytes(id))
                .query(this::row)
                .optional()
                .map(AuditLog::forCompany)
                .orElseThrow(() -> new NotFoundException("Audit record not found."));
    }

    // ---- platform view -------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<Entry> searchAll(Scope scope, Filter filter, Pageable page) {
        Query q = query(filter);
        if (scope.platformOnly()) {
            q.where.add(0, "tenant_id IS NULL");
        } else if (scope.tenantId() != null) {
            q.where.add(0, "tenant_id = ?");
            q.params.add(0, UuidBytes.toBytes(scope.tenantId()));
        }
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("platform console: audit search")) {
            return run(q, page);
        }
    }

    @Transactional(readOnly = true)
    public Entry getAny(UUID id) {
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("platform console: audit record")) {
            return jdbc.sql(SELECT + " WHERE id = ?")
                    .param(UuidBytes.toBytes(id))
                    .query(this::row)
                    .optional()
                    .orElseThrow(() -> new NotFoundException("Audit record not found."));
        }
    }

    // ---- internals -----------------------------------------------------------------------------------

    private static final String SELECT =
            """
            SELECT id, occurred_at, action, category, entity_type, entity_id, actor_id, actor_type, actor_name,
                ip, user_agent, CAST(changes AS CHAR), tenant_id, workspace_id, trace_id
            FROM audit_event""";

    private static final class Query {
        final List<String> where = new ArrayList<>();
        final List<Object> params = new ArrayList<>();
    }

    private static Query query(Filter f) {
        Query q = new Query();
        if (f.category() != null && !f.category().isBlank()) {
            try {
                q.where.add("category = ?");
                q.params.add(AuditCategory.valueOf(f.category()).name());
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown category: " + f.category());
            }
        }
        if (f.action() != null && !f.action().isBlank()) {
            if (!ACTION_FILTER.matcher(f.action()).matches()) {
                throw new BadRequestException(
                        ErrorCodes.VALIDATION_FAILED, "An action looks like identity.user.invited.");
            }
            q.where.add("action LIKE ?");
            q.params.add(f.action().replace("_", "\\_") + "%");
        }
        if (f.actorId() != null) {
            q.where.add("actor_id = ?");
            q.params.add(UuidBytes.toBytes(f.actorId()));
        }
        if (f.entityType() != null && !f.entityType().isBlank()) {
            if (!ENTITY_TYPE.matcher(f.entityType()).matches()) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown entity type.");
            }
            q.where.add("entity_type = ?");
            q.params.add(f.entityType());
        }
        if (f.entityId() != null) {
            q.where.add("entity_id = ?");
            q.params.add(UuidBytes.toBytes(f.entityId()));
        }
        if (f.from() != null && f.to() != null && f.from().isAfter(f.to())) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "The start must be before the end.");
        }
        if (f.from() != null) {
            q.where.add("occurred_at >= ?");
            q.params.add(Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            q.where.add("occurred_at < ?");
            q.params.add(Timestamp.from(f.to()));
        }
        return q;
    }

    private Page<Entry> run(Query q, Pageable page) {
        String where = q.where.isEmpty() ? "" : " WHERE " + String.join(" AND ", q.where);
        long total = jdbc.sql("SELECT COUNT(*) FROM audit_event" + where)
                .params(q.params)
                .query(Long.class)
                .single();
        List<Object> params = new ArrayList<>(q.params);
        params.add(page.getPageSize());
        params.add(page.getOffset());
        List<Entry> rows = total == 0
                ? List.of()
                : jdbc.sql(SELECT + where + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?")
                        .params(params)
                        .query(this::row)
                        .list();
        return new PageImpl<>(rows, page, total);
    }

    /** What a company sees: MailPilot staff stay anonymous (no name, id, address or browser). */
    static Entry forCompany(Entry e) {
        if (!"PLATFORM".equals(e.actorType())) {
            return e;
        }
        return new Entry(
                e.id(),
                e.occurredAt(),
                e.action(),
                e.category(),
                e.entityType(),
                e.entityId(),
                null,
                e.actorType(),
                STAFF,
                null,
                null,
                e.changes(),
                e.tenantId(),
                e.workspaceId(),
                e.traceId());
    }

    private Entry row(ResultSet rs, int i) throws SQLException {
        JsonNode changes;
        try {
            changes = json.readTree(rs.getString(12));
        } catch (JsonProcessingException ex) {
            changes = json.createObjectNode();
        }
        return new Entry(
                UuidBytes.fromBytes(rs.getBytes(1)),
                rs.getTimestamp(2).toInstant(),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                fromBytes(rs.getBytes(6)),
                fromBytes(rs.getBytes(7)),
                rs.getString(8),
                rs.getString(9),
                rs.getString(10),
                rs.getString(11),
                changes,
                fromBytes(rs.getBytes(13)),
                fromBytes(rs.getBytes(14)),
                rs.getString(15));
    }

    private static UUID fromBytes(byte[] b) {
        return b == null ? null : UuidBytes.fromBytes(b);
    }

    private static byte[] bytes(UUID id) {
        return id == null ? null : UuidBytes.toBytes(id);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static UUID uuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
