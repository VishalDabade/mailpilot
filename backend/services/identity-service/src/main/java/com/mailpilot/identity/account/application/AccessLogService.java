package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.identity.account.application.AccessViews.AccessEventView;
import com.mailpilot.identity.account.application.AccessViews.PermissionChangeView;
import com.mailpilot.identity.account.domain.AccessEvent;
import com.mailpilot.identity.account.domain.AccessEventRepository;
import com.mailpilot.identity.account.domain.PermissionChange;
import com.mailpilot.identity.account.domain.PermissionChangeRepository;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The access log (refused requests) and the permission change history, for the Security screens. */
@Service
public class AccessLogService {

    private static final Logger log = LoggerFactory.getLogger(AccessLogService.class);

    static final Duration RETENTION = Duration.ofDays(180);

    /** One refused request, as the security library reports it. */
    public record Denial(
            Instant occurredAt,
            UUID userId,
            String method,
            String path,
            String permission,
            String outcome,
            String ip) {}

    private final AccessEventRepository events;
    private final PermissionChangeRepository changes;
    private final UserAccountRepository users;
    private final Clock clock;

    public AccessLogService(
            AccessEventRepository events,
            PermissionChangeRepository changes,
            UserAccountRepository users,
            Clock clock) {
        this.events = events;
        this.changes = changes;
        this.users = users;
        this.clock = clock;
    }

    /** Own transaction: written even when the refused request's work rolls back. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Denial d) {
        events.save(
                new AccessEvent(d.userId(), d.occurredAt(), d.method(), d.path(), d.permission(), d.outcome(), d.ip()));
    }

    @Transactional(readOnly = true)
    public Page<AccessEventView> accessEvents(PageQuery query) {
        Page<AccessEvent> page = events.findAll(
                AccessSpecifications.accessEvents(query),
                PageRequest.of(query.page(), query.size(), Sort.by(Sort.Direction.DESC, "occurredAt", "id")));
        Map<UUID, UserAccount> people = people(page.getContent().stream()
                .map(AccessEvent::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        return page.map(e -> {
            UserAccount u = e.getUserId() == null ? null : people.get(e.getUserId());
            return new AccessEventView(
                    e.getId(),
                    e.getOccurredAt(),
                    e.getUserId(),
                    u == null ? null : u.getName(),
                    u == null ? null : u.getEmail(),
                    e.getMethod(),
                    e.getPath(),
                    e.getPermission(),
                    e.getOutcome(),
                    e.getIp());
        });
    }

    @Transactional(readOnly = true)
    public Page<PermissionChangeView> permissionChanges(PageQuery query) {
        Page<PermissionChange> page = changes.findAll(
                AccessSpecifications.permissionChanges(query),
                PageRequest.of(query.page(), query.size(), Sort.by(Sort.Direction.DESC, "occurredAt", "id")));
        Map<UUID, UserAccount> actors = people(
                page.getContent().stream().map(PermissionChange::getActorId).collect(Collectors.toSet()));
        return page.map(c -> {
            UserAccount actor = actors.get(c.getActorId());
            return new PermissionChangeView(
                    c.getId(),
                    c.getOccurredAt(),
                    c.getActorId(),
                    actor == null ? null : actor.getName(),
                    c.getTargetType().name(),
                    c.getTargetId(),
                    c.getTargetName(),
                    c.getPermission(),
                    c.getChange().name(),
                    c.getDetail());
        });
    }

    /** Refused requests older than 180 days go; the change history is kept. */
    @Transactional
    public void removeOld() {
        int removed = events.deleteOlderThan(clock.instant().minus(RETENTION));
        if (removed > 0) {
            log.info("{} old access log record(s) removed", removed);
        }
    }

    private Map<UUID, UserAccount> people(Set<UUID> ids) {
        Map<UUID, UserAccount> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            users.findAllById(ids).forEach(u -> byId.put(u.getId(), u));
        }
        return byId;
    }
}
