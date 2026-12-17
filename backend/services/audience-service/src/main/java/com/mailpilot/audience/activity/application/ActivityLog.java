package com.mailpilot.audience.activity.application;

import com.mailpilot.audience.activity.domain.ActivityEntry;
import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import com.mailpilot.audience.activity.domain.ActivityRepository;
import com.mailpilot.common.audit.actor.ActorContext;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The timeline of contacts and lists (later groups): what happened, when and by whom. Written in the
 * transaction of the change, so it never shows something that did not happen.
 */
@Service
public class ActivityLog {

    /** One entry as screens show it. {@code details} depend on the type. */
    public record ActivityView(
            UUID id, String type, Instant occurredAt, String actorName, Map<String, Object> details) {}

    /** @param nextBefore pass as {@code before} for the next page; null on the last page */
    public record ActivityPage(List<ActivityView> items, UUID nextBefore) {}

    private final ActivityRepository entries;
    private final Clock clock;

    public ActivityLog(ActivityRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(SubjectType subject, UUID subjectId, String type, Map<String, Object> details) {
        record(subject, subjectId, type, Instant.now(clock), details);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(SubjectType subject, UUID subjectId, String type, Instant at, Map<String, Object> details) {
        UUID actor = ActorContext.currentOrSystem();
        entries.save(new ActivityEntry(subject, subjectId, type, at, actor, actorName(actor), details));
    }

    private static String actorName(UUID actor) {
        return ActorContext.SYSTEM.equals(actor)
                ? "MailPilot"
                : ActorContext.currentName().orElse("Someone");
    }

    /** The same entry for many subjects at once (bulk changes), inserted in batches. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordMany(SubjectType subject, Collection<UUID> subjectIds, String type, Map<String, Object> details) {
        if (subjectIds.isEmpty()) {
            return;
        }
        Instant at = Instant.now(clock);
        UUID actor = ActorContext.currentOrSystem();
        String name = actorName(actor);
        List<ActivityEntry> batch = new ArrayList<>(subjectIds.size());
        for (UUID id : subjectIds) {
            batch.add(new ActivityEntry(subject, id, type, at, actor, name, details));
        }
        entries.saveAll(batch);
    }

    @Transactional(readOnly = true)
    public ActivityPage page(SubjectType subject, UUID subjectId, UUID before, int size) {
        List<ActivityView> items = entries.page(subject, subjectId, before, Limit.of(size + 1)).stream()
                .map(a -> new ActivityView(a.getId(), a.getType(), a.getOccurredAt(), a.getActorName(), a.getDetails()))
                .toList();
        if (items.size() > size) {
            return new ActivityPage(items.subList(0, size), items.get(size - 1).id());
        }
        return new ActivityPage(items, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void removeFor(SubjectType subject, List<UUID> subjectIds) {
        if (!subjectIds.isEmpty()) {
            entries.removeFor(subject, subjectIds);
        }
    }
}
