package com.mailpilot.audience.bulk.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.audience.bulk.domain.BulkAction;
import com.mailpilot.audience.bulk.domain.BulkActionRepository;
import com.mailpilot.audience.bulk.domain.BulkActionType;
import com.mailpilot.audience.bulk.domain.BulkStatus;
import com.mailpilot.audience.contact.application.ContactBulk;
import com.mailpilot.audience.contact.application.ContactBulk.Outcome;
import com.mailpilot.audience.contact.domain.ContactStatus;
import com.mailpilot.audience.contact.domain.SuppressionReason;
import com.mailpilot.audience.group.application.GroupService;
import com.mailpilot.audience.list.application.ListService;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.AuditPause;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.security.MailPilotAuthentication;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.web.error.MailPilotException;
import com.mailpilot.common.web.id.UuidV7;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs bulk actions, 1,000 contacts per transaction, saving the progress with each batch, so an action
 * stopped by a restart carries on from its last batch. Each batch acts as the person who started the
 * action, with the access they had then. Per-contact audit events are paused; one audit event for the
 * whole action is written at the end, and background actions notify their owner.
 */
@Service
public class BulkRunner {

    private static final Logger log = LoggerFactory.getLogger(BulkRunner.class);

    static final int BATCH = 1000;

    public static final String FINISHED = "audience.bulk_finished";
    public static final String FAILED = "audience.bulk_failed";

    private final BulkActionRepository bulks;
    private final ContactBulk contacts;
    private final ListService lists;
    private final GroupService groups;
    private final AuditEventPublisher audit;
    private final Notifier notifier;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public BulkRunner(
            BulkActionRepository bulks,
            ContactBulk contacts,
            ListService lists,
            GroupService groups,
            AuditEventPublisher audit,
            Notifier notifier,
            PlatformTransactionManager transactions,
            ObjectMapper json,
            Clock clock) {
        this.bulks = bulks;
        this.contacts = contacts;
        this.lists = lists;
        this.groups = groups;
        this.audit = audit;
        this.notifier = notifier;
        this.tx = new TransactionTemplate(transactions);
        this.json = json;
        this.clock = clock;
    }

    /** After a restart, actions that were running are queued again; they carry on where they were. */
    public int resumeInterrupted() {
        Integer n = tx.execute(s -> bulks.requeueRunning());
        return n == null ? 0 : n;
    }

    /** Runs the oldest waiting action to its end. @return false when none was waiting */
    public boolean runNext() {
        Optional<UUID> next = tx.execute(s -> bulks.claimNext(Instant.now(clock)));
        if (next == null || next.isEmpty()) {
            return false;
        }
        run(next.get());
        return true;
    }

    /** Runs this action now, in the caller's thread (small actions), if it is still waiting. */
    public void runNow(UUID id) {
        Optional<UUID> claimed = tx.execute(s -> bulks.claim(id, Instant.now(clock)));
        if (claimed != null && claimed.isPresent()) {
            run(id);
        }
    }

    private void run(UUID id) {
        BulkAction b = bulks.findById(id).orElseThrow();
        MailPilotPrincipal actor = json.convertValue(b.getActor(), MailPilotPrincipal.class);
        BulkStatus end = BulkStatus.DONE;
        String message = null;
        int next = b.getNextPosition();
        try {
            while (next < b.getTotalCount()) {
                if (Boolean.TRUE.equals(tx.execute(s -> bulks.cancelRequested(id)))) {
                    end = BulkStatus.CANCELLED;
                    break;
                }
                int from = next;
                int to = Math.min(next + BATCH, b.getTotalCount());
                as(
                        actor,
                        b.getOwnerName(),
                        () -> tx.execute(s -> AuditPause.during(() -> {
                            List<UUID> ids = bulks.targets(id, from, to);
                            Outcome o = ids.isEmpty() ? new Outcome(0, 0) : apply(b, ids);
                            bulks.progressed(id, to, o.changed(), o.skipped());
                            return o;
                        })));
                next = to;
            }
        } catch (MailPilotException e) {
            end = BulkStatus.FAILED;
            message = e.getMessage();
        } catch (RuntimeException e) {
            log.error("Bulk action {} stopped", id, e);
            end = BulkStatus.FAILED;
            message = "The bulk action stopped because of an unexpected error";
        }
        finish(id, end, message);
    }

    /** One batch: the change for these contacts. */
    private Outcome apply(BulkAction b, List<UUID> ids) {
        Map<String, Object> p = b.getParams();
        UUID scope = p.get(BulkService.SCOPE) == null ? null : UUID.fromString((String) p.get(BulkService.SCOPE));
        BulkActionType type = b.getAction();
        return switch (type) {
            case STATUS ->
                contacts.status(ids, ContactStatus.valueOf((String) p.get("status")), (String) p.get("reason"), scope);
            case ADD_TAGS -> contacts.addTags(ids, contacts.checkTags(uuids(p.get("tagIds"))), scope);
            case REMOVE_TAGS -> contacts.removeTags(ids, contacts.checkTags(uuids(p.get("tagIds"))), scope);
            case SET_FIELD -> {
                String field = (String) p.get("field");
                yield contacts.setField(ids, field, contacts.checkFieldValue(field, p.get("value")), scope);
            }
            case OWNER ->
                contacts.owner(ids, UUID.fromString((String) p.get("ownerId")), (String) p.get("ownerName"), scope);
            case DELETE -> contacts.delete(ids, scope);
            case SUPPRESS ->
                contacts.suppress(
                        ids, SuppressionReason.valueOf((String) p.get("reason")), (String) p.get("note"), scope);
            case ADD_TO_LIST -> {
                int added = lists.addContacts(id(p, "listId"), ids).added();
                yield new Outcome(added, ids.size() - added);
            }
            case REMOVE_FROM_LIST -> {
                int removed = lists.removeContacts(id(p, "listId"), ids).removed();
                yield new Outcome(removed, ids.size() - removed);
            }
            case MOVE_TO_LIST -> {
                int moved = lists.moveContacts(id(p, "fromListId"), ids, id(p, "toListId"))
                        .moved();
                yield new Outcome(moved, ids.size() - moved);
            }
            case ADD_TO_GROUP -> {
                int added = (int) groups.addContacts(id(p, "groupId"), ids).added();
                yield new Outcome(added, ids.size() - added);
            }
            case REMOVE_FROM_GROUP -> {
                int removed = (int) groups.removeContacts(id(p, "groupId"), ids).removed();
                yield new Outcome(removed, ids.size() - removed);
            }
            case MOVE_TO_GROUP -> {
                int moved = (int) groups.moveContacts(id(p, "fromGroupId"), ids, id(p, "toGroupId"))
                        .moved();
                yield new Outcome(moved, ids.size() - moved);
            }
        };
    }

    private void finish(UUID id, BulkStatus end, String message) {
        tx.executeWithoutResult(s -> {
            Instant now = Instant.now(clock);
            bulks.dropTargets(id);
            bulks.finished(id, end.name(), message == null ? null : clip(message, 500), now);
            BulkAction b = bulks.findById(id).orElseThrow();
            Map<String, FieldChange> changes = new LinkedHashMap<>();
            changes.put("action", new FieldChange(null, b.getDescription()));
            changes.put("contacts", new FieldChange(null, b.getSelection()));
            changes.put("status", new FieldChange(null, end.name()));
            changes.put("changed", new FieldChange(null, b.getChangedCount()));
            changes.put("skipped", new FieldChange(null, b.getSkippedCount()));
            audit.publish(new AuditEvent(
                    UuidV7.generate(),
                    b.getAction() == BulkActionType.DELETE ? AuditAction.SOFT_DELETE : AuditAction.UPDATE,
                    "ContactBulkAction",
                    id.toString(),
                    b.getCreatedBy(),
                    null,
                    now,
                    changes,
                    b.getOwnerName()));
            if (b.isNotify()) {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("action", b.getDescription());
                params.put("contacts", b.getSelection());
                params.put("changed", String.valueOf(b.getChangedCount()));
                params.put("skipped", String.valueOf(b.getSkippedCount()));
                params.put("outcome", end == BulkStatus.CANCELLED ? "was stopped" : "finished");
                if (message != null) {
                    params.put("reason", message);
                }
                notifier.notify(
                        end == BulkStatus.FAILED ? FAILED : FINISHED,
                        new Recipient(b.getCreatedBy(), b.getOwnerEmail(), b.getOwnerName()),
                        params,
                        "/contacts/bulk?action=" + id);
            }
        });
        log.info("Bulk action {} ended: {}", id, end);
    }

    /** Runs {@code work} as the person who started the action, then puts the caller's identity back. */
    private static <T> T as(MailPilotPrincipal actor, String name, Supplier<T> work) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new MailPilotAuthentication(actor, null, List.of()));
        SecurityContextHolder.setContext(context);
        try (ActorContext.Scope ignored = ActorContext.bind(actor.userId(), name)) {
            return work.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private static UUID id(Map<String, Object> p, String key) {
        return UUID.fromString((String) p.get(key));
    }

    private static List<UUID> uuids(Object o) {
        return ((List<?>) o)
                .stream().map(x -> UUID.fromString(String.valueOf(x))).toList();
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
