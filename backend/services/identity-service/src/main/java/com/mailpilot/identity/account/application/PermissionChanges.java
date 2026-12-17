package com.mailpilot.identity.account.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.trace.TraceIds;
import com.mailpilot.identity.account.domain.PermissionChange;
import com.mailpilot.identity.account.domain.PermissionChange.Change;
import com.mailpilot.identity.account.domain.PermissionChange.TargetType;
import com.mailpilot.identity.account.domain.PermissionChangeRepository;
import com.mailpilot.identity.account.domain.PermissionOverride;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Writes the history of access changes, in the transaction of the change itself, and sends the same
 * changes to the audit log (F-05). Role creation, renaming and deletion reach the audit log as changes
 * of the role itself; grants, exceptions, role assignments and permission switches are collections
 * and settings the entity events do not see, so they are sent from here.
 */
@Component
class PermissionChanges {

    /** Already in the audit log as changes of the Role entity. */
    private static final Set<Change> ENTITY_EVENTS =
            EnumSet.of(Change.ROLE_CREATED, Change.ROLE_RENAMED, Change.ROLE_DELETED);

    private final PermissionChangeRepository changes;
    private final AuditEventPublisher audit;

    PermissionChanges(PermissionChangeRepository changes, AuditEventPublisher audit) {
        this.changes = changes;
        this.audit = audit;
    }

    /** One line per permission a role gained, lost or changed the scope of. */
    void roleGrants(
            UUID actor,
            Instant now,
            UUID roleId,
            String roleName,
            Map<String, String> before,
            Map<String, String> after) {
        List<PermissionChange> rows = new ArrayList<>();
        for (String permission : union(before, after)) {
            String was = before.get(permission);
            String is = after.get(permission);
            if (Objects.equals(was, is)) {
                continue;
            }
            Change change = was == null ? Change.ADDED : is == null ? Change.REMOVED : Change.SCOPE_CHANGED;
            String detail = change == Change.SCOPE_CHANGED ? was + " → " + is : Objects.requireNonNullElse(is, was);
            rows.add(row(actor, now, TargetType.ROLE, roleId.toString(), roleName, permission, change, detail));
        }
        save(rows);
    }

    void userOverrides(
            UUID actor,
            Instant now,
            UUID userId,
            String userName,
            Map<String, PermissionOverride> before,
            Map<String, PermissionOverride> after) {
        List<PermissionChange> rows = new ArrayList<>();
        for (String permission : union(before, after)) {
            PermissionOverride was = before.get(permission);
            PermissionOverride is = after.get(permission);
            if (is != null && is.sameAs(was)) {
                continue;
            }
            Change change;
            String detail;
            if (is == null) {
                change = Change.EXCEPTION_REMOVED;
                detail = describe(was);
            } else {
                change = is.getEffect() == PermissionOverride.Effect.GRANT ? Change.GRANTED : Change.DENIED;
                detail = was == null ? describe(is) : describe(was) + " → " + describe(is);
            }
            rows.add(row(actor, now, TargetType.USER, userId.toString(), userName, permission, change, detail));
        }
        save(rows);
    }

    /** The roles a user gained and lost in one change: one audit entry. */
    void roleAssignments(
            UUID actor, Instant now, UUID userId, String userName, List<String> added, List<String> removed) {
        List<PermissionChange> rows = new ArrayList<>();
        added.forEach(name -> rows.add(
                row(actor, now, TargetType.USER, userId.toString(), userName, null, Change.ROLE_ASSIGNED, name)));
        removed.forEach(name -> rows.add(
                row(actor, now, TargetType.USER, userId.toString(), userName, null, Change.ROLE_UNASSIGNED, name)));
        save(rows);
    }

    void record(
            UUID actor,
            Instant now,
            TargetType type,
            String targetId,
            String targetName,
            String permission,
            Change change,
            String detail) {
        save(List.of(row(actor, now, type, targetId, targetName, permission, change, detail)));
    }

    private void save(List<PermissionChange> rows) {
        if (rows.isEmpty()) {
            return;
        }
        changes.saveAll(rows);
        Map<String, List<PermissionChange>> byTarget = new LinkedHashMap<>();
        for (PermissionChange row : rows) {
            if (!ENTITY_EVENTS.contains(row.getChange())) {
                byTarget.computeIfAbsent(row.getTargetType() + "/" + row.getTargetId(), k -> new ArrayList<>())
                        .add(row);
            }
        }
        byTarget.values().forEach(this::publish);
    }

    /** One audit entry per changed role, user or permission: each line is a field, before → after. */
    private void publish(List<PermissionChange> rows) {
        PermissionChange first = rows.getFirst();
        Map<String, FieldChange> fields = new LinkedHashMap<>();
        for (PermissionChange row : rows) {
            fields.put(fieldOf(row), valuesOf(row));
        }
        audit.publish(new AuditEvent(
                UuidV7.generate(),
                AuditAction.UPDATE,
                entityTypeOf(first.getTargetType()),
                first.getTargetId(),
                first.getActorId(),
                TraceIds.current(),
                first.getOccurredAt(),
                fields,
                ActorContext.currentName().orElse(null)));
    }

    private static String entityTypeOf(TargetType type) {
        return switch (type) {
            case ROLE -> "RoleAccess";
            case USER -> "UserAccess";
            case PERMISSION -> "Permission";
        };
    }

    private static String fieldOf(PermissionChange row) {
        return switch (row.getChange()) {
            case ROLE_ASSIGNED, ROLE_UNASSIGNED -> "role: " + row.getDetail();
            case ACTIVATED, DEACTIVATED -> "status";
            default ->
                Objects.requireNonNullElse(row.getPermission(), row.getChange().name());
        };
    }

    private static FieldChange valuesOf(PermissionChange row) {
        String detail = row.getDetail();
        return switch (row.getChange()) {
            case ROLE_ASSIGNED -> new FieldChange(null, "assigned");
            case ROLE_UNASSIGNED -> new FieldChange("assigned", null);
            case ACTIVATED -> new FieldChange("INACTIVE", "ACTIVE");
            case DEACTIVATED -> new FieldChange("ACTIVE", "INACTIVE");
            case REMOVED, EXCEPTION_REMOVED -> new FieldChange(detail, null);
            default -> {
                int arrow = detail == null ? -1 : detail.indexOf(" → ");
                yield arrow < 0
                        ? new FieldChange(null, detail)
                        : new FieldChange(detail.substring(0, arrow), detail.substring(arrow + 3));
            }
        };
    }

    private static String describe(PermissionOverride o) {
        return o.getEffect() == PermissionOverride.Effect.DENY ? "DENY" : "GRANT " + o.getScope();
    }

    private static TreeSet<String> union(Map<String, ?> a, Map<String, ?> b) {
        TreeSet<String> all = new TreeSet<>(a.keySet());
        all.addAll(b.keySet());
        return all;
    }

    private static PermissionChange row(
            UUID actor,
            Instant now,
            TargetType type,
            String targetId,
            String targetName,
            String permission,
            Change change,
            String detail) {
        return new PermissionChange(actor, now, type, targetId, targetName, permission, change, detail);
    }
}
