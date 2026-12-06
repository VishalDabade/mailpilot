package com.mailpilot.identity.session.api;

import com.mailpilot.identity.session.application.SessionRegistry;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** A browser session ended on the server (sign-out or idle timeout): close its record. */
@Component
public class SessionEndListener implements HttpSessionListener {

    private final SessionRegistry registry;

    public SessionEndListener(SessionRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        if (event.getSession().getAttribute(SessionTrackingFilter.SESSION_ID) instanceof UUID id) {
            registry.closed(id, SessionRegistry.SIGNED_OUT);
        }
    }
}
