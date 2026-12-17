package com.mailpilot.identity.authserver.infrastructure;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import org.springframework.core.annotation.Order;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends a sign-in session older than the maximum (30 days), however active it is. Runs right after
 * Spring Session's filter (which provides the session) and before Spring Security, so the request
 * is then treated as not signed in.
 */
@Component
@Order(SessionRepositoryFilter.DEFAULT_ORDER + 1)
public class SessionMaxAgeFilter extends OncePerRequestFilter {

    private final long maxAgeMillis;
    private final Clock clock;

    public SessionMaxAgeFilter(IdentityProperties props, Clock clock) {
        this.maxAgeMillis = props.sessionMaxAge().toMillis();
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null && clock.millis() - session.getCreationTime() > maxAgeMillis) {
            session.invalidate();
        }
        chain.doFilter(request, response);
    }
}
