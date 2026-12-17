package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.application.AccessViews.SessionView;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sign-in sessions: people see and end their own; admins with access.session.* see and end
 * everyone's. Ending a session stops new tokens at once; an access token already issued stays valid
 * until it expires (at most 15 minutes).
 */
@Service
public class SessionService {

    public static final String SESSION_NOT_FOUND = "SESSION_NOT_FOUND";

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);

    private final SignInSessions sessions;
    private final UserAccountRepository users;

    public SessionService(SignInSessions sessions, UserAccountRepository users) {
        this.sessions = sessions;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<SessionView> mine(UUID userId) {
        return views(sessions.of(userId));
    }

    public void endMine(UUID userId, String ref) {
        if (!sessions.end(userId, ref)) {
            throw new NotFoundException(SESSION_NOT_FOUND, "Session not found");
        }
        log.info("User {} ended one of their sessions", userId);
    }

    @Transactional(readOnly = true)
    public List<SessionView> all() {
        return views(sessions.all());
    }

    public void end(UUID callerId, String ref) {
        SignInSessions.SessionInfo session =
                sessions.find(ref).orElseThrow(() -> new NotFoundException(SESSION_NOT_FOUND, "Session not found"));
        sessions.end(session.userId(), ref);
        log.info("Session of user {} ended by {}", session.userId(), callerId);
    }

    private List<SessionView> views(List<SignInSessions.SessionInfo> list) {
        Map<UUID, UserAccount> people =
                users
                        .findAllById(list.stream()
                                .map(SignInSessions.SessionInfo::userId)
                                .distinct()
                                .toList())
                        .stream()
                        .collect(Collectors.toMap(UserAccount::getId, Function.identity()));
        return list.stream()
                .sorted(Comparator.comparing(SignInSessions.SessionInfo::lastAccessedAt)
                        .reversed())
                .map(s -> {
                    UserAccount u = people.get(s.userId());
                    return new SessionView(
                            s.ref(),
                            s.userId(),
                            u == null ? null : u.getName(),
                            u == null ? null : u.getEmail(),
                            s.createdAt(),
                            s.lastAccessedAt(),
                            s.expiresAt(),
                            s.ip(),
                            s.userAgent());
                })
                .toList();
    }
}
