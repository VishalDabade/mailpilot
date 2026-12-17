package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.SignInSessions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

/**
 * Sign-in sessions in PostgreSQL (Spring Session JDBC, table identity_session). A session is named
 * by a hash of its id outside this class: the id itself would let whoever sees it use the session.
 */
@Component
class JdbcSignInSessions implements SignInSessions {

    /** Session attributes written at sign-in, shown in the session list. */
    static final String IP = "mailpilot.signIn.ip";

    static final String USER_AGENT = "mailpilot.signIn.userAgent";

    private final FindByIndexNameSessionRepository<? extends Session> repository;
    private final JdbcTemplate jdbc;
    private final IdentityProperties props;
    private final Clock clock;

    JdbcSignInSessions(
            FindByIndexNameSessionRepository<? extends Session> repository,
            JdbcTemplate jdbc,
            IdentityProperties props,
            Clock clock) {
        this.repository = repository;
        this.jdbc = jdbc;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public List<SignInSessions.SessionInfo> of(UUID userId) {
        return live(repository.findByPrincipalName(userId.toString()).values())
                .map(s -> view(userId, s))
                .toList();
    }

    @Override
    public List<SignInSessions.SessionInfo> all() {
        List<String> principals = jdbc.queryForList(
                "SELECT DISTINCT principal_name FROM identity_session WHERE principal_name IS NOT NULL AND expiry_time > ?",
                String.class,
                clock.millis());
        return principals.stream()
                .map(JdbcSignInSessions::userId)
                .filter(Objects::nonNull)
                .flatMap(id -> of(id).stream())
                .toList();
    }

    @Override
    public boolean end(UUID userId, String ref) {
        Optional<? extends Session> found = live(repository
                        .findByPrincipalName(userId.toString())
                        .values())
                .filter(s -> refOf(s.getId()).equals(ref))
                .findFirst();
        found.ifPresent(s -> repository.deleteById(s.getId()));
        return found.isPresent();
    }

    @Override
    public int endAll(UUID userId, String keepSessionId) {
        int ended = 0;
        for (Session s : repository.findByPrincipalName(userId.toString()).values()) {
            if (!s.getId().equals(keepSessionId)) {
                repository.deleteById(s.getId());
                ended++;
            }
        }
        return ended;
    }

    @Override
    public String refOf(String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    @Override
    public Optional<SignInSessions.SessionInfo> find(String ref) {
        return all().stream().filter(s -> s.ref().equals(ref)).findFirst();
    }

    private <S extends Session> Stream<S> live(Collection<S> sessions) {
        Instant now = clock.instant();
        return sessions.stream()
                .filter(s -> !s.isExpired())
                .filter(s -> s.getCreationTime().plus(props.sessionMaxAge()).isAfter(now));
    }

    private SignInSessions.SessionInfo view(UUID userId, Session s) {
        Instant idleEnd = s.getLastAccessedTime().plus(s.getMaxInactiveInterval());
        Instant maxEnd = s.getCreationTime().plus(props.sessionMaxAge());
        return new SignInSessions.SessionInfo(
                refOf(s.getId()),
                userId,
                s.getCreationTime(),
                s.getLastAccessedTime(),
                idleEnd.isBefore(maxEnd) ? idleEnd : maxEnd,
                s.getAttribute(IP),
                s.getAttribute(USER_AGENT));
    }

    private static UUID userId(String principal) {
        try {
            return UUID.fromString(principal);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
