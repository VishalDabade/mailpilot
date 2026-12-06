package com.mailpilot.platform.workspace.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.QuotaExceededException;
import com.mailpilot.platform.PlatformEvents;
import com.mailpilot.platform.plan.domain.PlanMetric;
import com.mailpilot.platform.subscription.application.SubscriptionService;
import com.mailpilot.platform.workspace.domain.Workspace;
import com.mailpilot.platform.workspace.domain.WorkspaceRepository;
import java.text.Normalizer;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Workspaces of the caller's tenant (module 2.2). Tenant filtering is automatic. */
@Service
public class WorkspaceService {

    private final WorkspaceRepository workspaces;
    private final SubscriptionService subscriptions;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;
    private final Clock clock;

    public WorkspaceService(
            WorkspaceRepository workspaces,
            SubscriptionService subscriptions,
            OutboxEventPublisher events,
            AuditRecorder audit,
            Clock clock) {
        this.workspaces = workspaces;
        this.subscriptions = subscriptions;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    public record WorkspaceView(
            UUID id,
            String name,
            String slug,
            boolean defaultWorkspace,
            String timeZone,
            String locale,
            Long version) {}

    public record WorkspaceInput(String name, String timeZone, String locale) {}

    @Transactional(readOnly = true)
    public List<WorkspaceView> list() {
        return workspaces.findByDeletedAtIsNullOrderByDefaultWorkspaceDescNameAsc().stream()
                .map(WorkspaceService::view)
                .toList();
    }

    @Transactional
    public WorkspaceView create(WorkspaceInput input) {
        long active = workspaces.countByDeletedAtIsNull();
        subscriptions.hardLimit(PlanMetric.WORKSPACES).ifPresent(limit -> {
            if (active >= limit) {
                throw new QuotaExceededException("Your plan allows " + limit + " workspace" + (limit == 1 ? "" : "s")
                        + ". Upgrade the plan or delete a workspace first.");
            }
        });
        Workspace w = new Workspace(
                UuidV7.next(), input.name().strip(), uniqueSlug(input.name()), false, input.timeZone(), input.locale());
        workspaces.saveAndFlush(w);
        changed(w, "ACTIVE");
        audit.record("platform.workspace.created", "Workspace", w.getId(), Map.of("name", w.getName()));
        return view(w);
    }

    @Transactional
    public WorkspaceView update(UUID id, WorkspaceInput input) {
        Workspace w = find(id);
        w.update(input.name().strip(), input.timeZone(), input.locale());
        workspaces.flush();
        changed(w, "ACTIVE");
        audit.record(
                "platform.workspace.updated",
                "Workspace",
                id,
                Map.of("name", w.getName(), "timeZone", w.getTimeZone()));
        return view(w);
    }

    @Transactional
    public void delete(UUID id) {
        Workspace w = find(id);
        if (w.isDefaultWorkspace()) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION, "The default workspace cannot be deleted.");
        }
        w.delete(clock.instant());
        changed(w, "DELETED");
        audit.record("platform.workspace.deleted", "Workspace", id, Map.of("name", w.getName()));
    }

    /** Creates the tenant's first workspace during provisioning (no plan check: every tenant has one). */
    @Transactional
    public Workspace createDefault(UUID id, String timeZone, String locale) {
        Workspace w = new Workspace(id, "Main workspace", "main", true, timeZone, locale);
        workspaces.saveAndFlush(w);
        changed(w, "ACTIVE");
        return w;
    }

    private Workspace find(UUID id) {
        return workspaces
                .findById(id)
                .filter(w -> !w.isDeleted())
                .orElseThrow(() -> new NotFoundException("Workspace not found."));
    }

    private void changed(Workspace w, String status) {
        events.publish(
                PlatformEvents.WORKSPACE_CHANGED,
                1,
                "Workspace",
                w.getId(),
                Map.of("workspaceId", w.getId(), "name", w.getName(), "status", status));
    }

    private String uniqueSlug(String name) {
        String base = slug(name);
        String candidate = base;
        for (int i = 2; workspaces.existsBySlugAndDeletedAtIsNull(candidate); i++) {
            candidate = base + "-" + i;
        }
        return candidate;
    }

    static String slug(String name) {
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        String slug =
                ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        slug = slug.isEmpty() ? "workspace" : slug;
        return slug.length() > 48 ? slug.substring(0, 48) : slug;
    }

    private static WorkspaceView view(Workspace w) {
        return new WorkspaceView(
                w.getId(),
                w.getName(),
                w.getSlug(),
                w.isDefaultWorkspace(),
                w.getTimeZone(),
                w.getLocale(),
                w.getVersion());
    }
}
