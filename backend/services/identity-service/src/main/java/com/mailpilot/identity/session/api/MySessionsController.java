package com.mailpilot.identity.session.api;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.session.application.SessionRegistry;
import com.mailpilot.identity.session.application.SessionRegistry.SessionView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person's own sessions (module 3.3). Everyone may manage their own; no permission. */
@RestController
public class MySessionsController {

    private final SessionRegistry sessions;

    public MySessionsController(SessionRegistry sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/api/v1/identity/me/sessions")
    public ApiResponse<List<SessionView>> list() {
        return ApiResponse.of(sessions.mine(
                MailPilotSecurity.currentUser().userId(),
                SessionRegistry.currentSessionId().orElse(null)));
    }

    @PostMapping("/api/v1/identity/me/sessions/{id}:end")
    public ApiResponse<Map<String, Integer>> end(@PathVariable UUID id) {
        sessions.endMine(MailPilotSecurity.currentUser().userId(), id);
        return ApiResponse.of(Map.of("ended", 1));
    }

    /** Signs out everywhere except the session this request comes from. */
    @PostMapping("/api/v1/identity/me/sessions:end-others")
    public ApiResponse<Map<String, Integer>> endOthers() {
        int ended = sessions.endOthers(
                MailPilotSecurity.currentUser().userId(),
                SessionRegistry.currentSessionId().orElse(null));
        return ApiResponse.of(Map.of("ended", ended));
    }
}
