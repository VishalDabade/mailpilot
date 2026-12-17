package com.mailpilot.identity.account.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The sign-in sessions of identity-service (Spring Session in PostgreSQL). */
public interface SignInSessions {

    /**
     * @param ref a hash of the session id: identifies the session without being able to use it
     */
    record SessionInfo(
            String ref,
            UUID userId,
            Instant createdAt,
            Instant lastAccessedAt,
            Instant expiresAt,
            String ip,
            String userAgent) {}

    List<SessionInfo> of(UUID userId);

    /** Every signed-in session, latest activity first. */
    List<SessionInfo> all();

    /** Ends one session of the user; false when there is no such session. */
    boolean end(UUID userId, String ref);

    /** Ends every session of the user except {@code keepSessionId} (may be null: end all). */
    int endAll(UUID userId, String keepSessionId);

    /** The reference of a session id, as {@link SessionInfo#ref()} gives it. */
    String refOf(String sessionId);

    Optional<SessionInfo> find(String ref);
}
