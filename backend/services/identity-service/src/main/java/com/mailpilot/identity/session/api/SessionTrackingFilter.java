package com.mailpilot.identity.session.api;

import com.mailpilot.identity.session.application.SessionRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.core.Ordered;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs before Spring Security on every request that carries an identity-service session (the sign-in
 * pages and the authorization endpoint; the bearer-token APIs have none). Registers a session once it
 * is signed in, refuses it once it was signed out elsewhere, and notes activity at most once a minute.
 */
@Component
public class SessionTrackingFilter extends OncePerRequestFilter implements Ordered {

    /** Session attribute: this session's id in {@code user_session}. */
    public static final String SESSION_ID = "mp.session.id";

    private static final String LAST_TOUCH = "mp.session.touched";
    private static final Duration TOUCH_EVERY = Duration.ofMinutes(1);

    private final SessionRegistry registry;
    private final Clock clock;

    public SessionTrackingFilter(SessionRegistry registry, Clock clock) {
        this.registry = registry;
        this.clock = clock;
    }

    @Override
    public int getOrder() {
        return SecurityProperties.DEFAULT_FILTER_ORDER - 10;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            track(request, session);
        }
        chain.doFilter(request, response);
    }

    private void track(HttpServletRequest request, HttpSession session) {
        if (session.getAttribute(SESSION_ID) instanceof UUID id) {
            if (registry.isEnded(id)) {
                session.invalidate(); // signed out from another session: sign in again
                return;
            }
            Instant now = clock.instant();
            if (!(session.getAttribute(LAST_TOUCH) instanceof Instant last)
                    || last.plus(TOUCH_EVERY).isBefore(now)) {
                registry.touch(id, request.getRemoteAddr());
                session.setAttribute(LAST_TOUCH, now);
            }
            return;
        }
        Object stored = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        if (!(stored instanceof SecurityContext context)) {
            return; // not signed in (or only half-way through two-step sign-in)
        }
        Authentication auth = context.getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return;
        }
        UUID userId;
        try {
            userId = UUID.fromString(auth.getName());
        } catch (IllegalArgumentException e) {
            return;
        }
        String key = loginKey(auth, request, session, context);
        UUID id = registry.register(userId, key, request.getRemoteAddr(), request.getHeader("User-Agent"));
        session.setAttribute(SESSION_ID, id);
        session.setAttribute(LAST_TOUCH, clock.instant());
    }

    /**
     * The sign-in's key: the session id Spring recorded at sign-in. It travels with the authorization to
     * the token endpoint, where it names the session in the access token.
     */
    private static String loginKey(
            Authentication auth, HttpServletRequest request, HttpSession session, SecurityContext context) {
        if (auth.getDetails() instanceof WebAuthenticationDetails d && d.getSessionId() != null) {
            return d.getSessionId();
        }
        String key = UUID.randomUUID().toString();
        if (auth instanceof AbstractAuthenticationToken token) {
            token.setDetails(new WebAuthenticationDetails(request.getRemoteAddr(), key));
            session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        }
        return key;
    }
}
