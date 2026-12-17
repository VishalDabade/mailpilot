package com.mailpilot.common.audit.event;

import java.util.function.Supplier;

/**
 * Stops {@link AuditEventListener} from writing one audit event per row while bulk work runs on this
 * thread, such as an import of a million contacts. The bulk work must record itself instead, with one
 * {@link AuditEvent} that says what it did.
 */
public final class AuditPause {

    private static final ThreadLocal<Boolean> PAUSED = new ThreadLocal<>();

    private AuditPause() {}

    /** Runs {@code work} without per-row audit events, then restores the previous state. */
    public static <T> T during(Supplier<T> work) {
        Boolean previous = PAUSED.get();
        PAUSED.set(Boolean.TRUE);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                PAUSED.remove();
            } else {
                PAUSED.set(previous);
            }
        }
    }

    /** Whether per-row audit events are paused on this thread. */
    public static boolean active() {
        return Boolean.TRUE.equals(PAUSED.get());
    }
}
