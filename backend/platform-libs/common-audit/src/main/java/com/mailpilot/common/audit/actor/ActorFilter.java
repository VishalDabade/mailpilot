package com.mailpilot.common.audit.actor;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sets {@link ActorContext} from the {@code X-User-Id} header the gateway forwards. Interim until
 * common-security (S2-03) derives the actor from the validated login token; at that point the header
 * is only trusted from the gateway. A malformed header is ignored (the change is then attributed to
 * SYSTEM), never fatal.
 */
public class ActorFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-User-Id";
    public static final String MDC_KEY = "actorId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UUID actor = parse(request.getHeader(HEADER));
        if (actor == null) {
            chain.doFilter(request, response);
            return;
        }
        ActorContext.set(actor);
        MDC.put(MDC_KEY, actor.toString());
        try {
            chain.doFilter(request, response);
        } finally {
            ActorContext.clear();
            MDC.remove(MDC_KEY);
        }
    }

    private static UUID parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
