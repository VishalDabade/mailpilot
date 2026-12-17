package com.mailpilot.common.audit.event;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.trace.TraceIds;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;

/**
 * Turns Hibernate inserts/updates/deletes of {@link AuditedEntity} subclasses into
 * {@link AuditEvent}s with field-level before/after values. Runs inside the transaction. Silent while
 * {@link AuditPause} is active (bulk work records itself).
 */
public class AuditEventListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    static final String MASK = "***";

    /** Bookkeeping fields: changing on every write, they would only add noise to the audit trail. */
    private static final Set<String> NOISE =
            Set.of("version", "createdAt", "createdBy", "updatedAt", "updatedBy", "id");

    private static final String DELETED_AT = "deletedAt";

    private final AuditEventPublisher publisher;
    private final Clock clock;
    private final Map<Class<?>, Set<String>> sensitiveFields = new ConcurrentHashMap<>();
    private final Map<Class<?>, Set<String>> notAuditedFields = new ConcurrentHashMap<>();

    public AuditEventListener(AuditEventPublisher publisher, Clock clock) {
        this.publisher = publisher;
        this.clock = clock;
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        if (!(event.getEntity() instanceof AuditedEntity entity)) {
            return;
        }
        Map<String, FieldChange> changes =
                diff(entity, event.getPersister().getPropertyNames(), null, event.getState());
        publish(AuditAction.CREATE, entity, changes);
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        if (!(event.getEntity() instanceof AuditedEntity entity)) {
            return;
        }
        String[] names = event.getPersister().getPropertyNames();
        Map<String, FieldChange> changes = diff(entity, names, event.getOldState(), event.getState());
        if (changes.isEmpty()) {
            return;
        }
        publish(actionFor(changes.get(DELETED_AT)), entity, changes);
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        if (!(event.getEntity() instanceof AuditedEntity entity)) {
            return;
        }
        Map<String, FieldChange> changes =
                diff(entity, event.getPersister().getPropertyNames(), event.getDeletedState(), null);
        publish(AuditAction.DELETE, entity, changes);
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private static AuditAction actionFor(FieldChange deletedAtChange) {
        if (deletedAtChange == null) {
            return AuditAction.UPDATE;
        }
        return deletedAtChange.after() != null ? AuditAction.SOFT_DELETE : AuditAction.RESTORE;
    }

    private Map<String, FieldChange> diff(AuditedEntity entity, String[] names, Object[] before, Object[] after) {
        Set<String> sensitive = sensitiveFieldsOf(entity.getClass());
        Set<String> skipped = fieldsOf(entity.getClass(), NotAudited.class, notAuditedFields);
        Map<String, FieldChange> changes = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            if (NOISE.contains(name) || skipped.contains(name)) {
                continue;
            }
            Object oldValue = before == null ? null : AuditValues.normalize(before[i]);
            Object newValue = after == null ? null : AuditValues.normalize(after[i]);
            if (Objects.equals(oldValue, newValue)) {
                continue;
            }
            if (sensitive.contains(name)) {
                changes.put(name, new FieldChange(oldValue == null ? null : MASK, newValue == null ? null : MASK));
            } else {
                changes.put(name, new FieldChange(oldValue, newValue));
            }
        }
        return changes;
    }

    private void publish(AuditAction action, AuditedEntity entity, Map<String, FieldChange> changes) {
        if (AuditPause.active()) {
            return;
        }
        publisher.publish(new AuditEvent(
                UuidV7.generate(),
                action,
                entity.getClass().getSimpleName(),
                String.valueOf(entity.getId()),
                ActorContext.currentOrSystem(),
                TraceIds.current(),
                Instant.now(clock),
                changes,
                ActorContext.currentName().orElse(null)));
    }

    private Set<String> sensitiveFieldsOf(Class<?> type) {
        return fieldsOf(type, Sensitive.class, sensitiveFields);
    }

    /** Names of the entity's fields (including inherited ones) carrying the annotation, cached per class. */
    private static Set<String> fieldsOf(
            Class<?> type, Class<? extends java.lang.annotation.Annotation> marker, Map<Class<?>, Set<String>> cache) {
        return cache.computeIfAbsent(type, t -> {
            Set<String> names = ConcurrentHashMap.newKeySet();
            for (Class<?> c = t; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.isAnnotationPresent(marker)) {
                        names.add(f.getName());
                    }
                }
            }
            return Set.copyOf(names);
        });
    }
}
