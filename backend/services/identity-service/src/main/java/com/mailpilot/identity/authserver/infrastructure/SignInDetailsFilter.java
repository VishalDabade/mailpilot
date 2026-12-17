package com.mailpilot.identity.authserver.infrastructure;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Notes where a signed-in session came from (address and browser) on its first request after the
 * sign-in, whichever way the person signed in, so the session list can show it.
 */
@Component
@Order(SessionRepositoryFilter.DEFAULT_ORDER + 2)
public class SignInDetailsFilter extends OncePerRequestFilter {

    private static final int MAX_USER_AGENT = 300;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null
                && session.getAttribute(JdbcSignInSessions.IP) == null
                && session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) != null) {
            String agent = request.getHeader("User-Agent");
            session.setAttribute(JdbcSignInSessions.IP, request.getRemoteAddr());
            session.setAttribute(
                    JdbcSignInSessions.USER_AGENT,
                    agent == null || agent.length() <= MAX_USER_AGENT ? agent : agent.substring(0, MAX_USER_AGENT));
        }
        chain.doFilter(request, response);
    }
}
