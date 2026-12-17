package com.mailpilot.common.security.web;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.security.MailPilotAuthentication;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.web.error.ErrorCodes;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs right after token authentication. The validated token is the source of truth:
 * <ul>
 *   <li>{@code X-User-Id}, if present, must equal the token subject;</li>
 *   <li>the actor recorded by audit and events is the token subject.</li>
 * </ul>
 * A mismatch is 403 (a forged header), never silently corrected.
 */
public class IdentityConsistencyFilter extends OncePerRequestFilter {

    private final SecurityErrorWriter errors;

    public IdentityConsistencyFilter(SecurityErrorWriter errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof MailPilotAuthentication mailpilot)) {
            chain.doFilter(request, response);
            return;
        }
        MailPilotPrincipal user = mailpilot.getPrincipal();

        String headerUser = request.getHeader("X-User-Id");
        if (headerUser != null && !headerUser.equalsIgnoreCase(user.userId().toString())) {
            errors.write(
                    response,
                    HttpStatus.FORBIDDEN,
                    ErrorCodes.IDENTITY_MISMATCH,
                    "User header does not match the token");
            return;
        }

        try (ActorContext.Scope actor = ActorContext.bind(user.userId(), user.name())) {
            chain.doFilter(request, response);
        }
    }
}
