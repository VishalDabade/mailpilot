package com.mailpilot.common.tenant;

import java.util.Optional;
import java.util.UUID;

/**
 * Tenant, workspace and actor of the current request or job. Bound by the security filter from the
 * validated token (never from client input) and always cleared at the end of the request.
 */
public final class TenantContext {

    private record Binding(UUID tenantId, UUID workspaceId, UUID actorId) {}

    private static final ThreadLocal<Binding> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    /** Binds the context; close the returned scope (try-with-resources) to restore the previous one. */
    public static Scope bind(UUID tenantId, UUID workspaceId, UUID actorId) {
        Binding previous = CURRENT.get();
        CURRENT.set(new Binding(tenantId, workspaceId, actorId));
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    public static Optional<UUID> tenantId() {
        Binding b = CURRENT.get();
        return Optional.ofNullable(b == null ? null : b.tenantId());
    }

    public static Optional<UUID> workspaceId() {
        Binding b = CURRENT.get();
        return Optional.ofNullable(b == null ? null : b.workspaceId());
    }

    public static Optional<UUID> actorId() {
        Binding b = CURRENT.get();
        return Optional.ofNullable(b == null ? null : b.actorId());
    }

    /** The bound tenant, or {@link TenantNotBoundException} (fail closed). */
    public static UUID requireTenantId() {
        return tenantId().orElseThrow(TenantNotBoundException::new);
    }

    /** Restores the previous binding; does not throw. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
