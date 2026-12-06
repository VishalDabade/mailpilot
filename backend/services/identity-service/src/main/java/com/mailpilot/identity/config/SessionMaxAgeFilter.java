package com.mailpilot.identity.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends the identity-service sign-in session at the latest {@code mailpilot.identity.session-max-age}
 * after it started (default 30 days), however active it is; the idle limit is
 * {@code server.servlet.session.timeout} (8 h). Silent renewal then fails and the app asks the person
 * to sign in again.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SessionMaxAgeFilter extends OncePerRequestFilter {

    private final IdentityProperties properties;
    private final Clock clock;

    public SessionMaxAgeFilter(IdentityProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            long age = clock.millis() - session.getCreationTime();
            if (age > properties.sessionMaxAge().toMillis()) {
                session.invalidate();
            }
        }
        chain.doFilter(request, response);
    }
}
