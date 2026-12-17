package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.identity.account.application.AccessViews.SessionView;
import com.mailpilot.identity.account.application.AccessViews.SignInView;
import com.mailpilot.identity.account.application.SessionService;
import com.mailpilot.identity.account.application.SignInHistory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Everyone's sign-in sessions and sign-in history, for admins. */
@RestController
@RequestMapping("/api/v1/identity")
@Tag(name = "Sessions", description = "Who is signed in, and the sign-in history")
public class SessionController {

    private final SessionService sessions;
    private final SignInHistory history;

    public SessionController(SessionService sessions, SignInHistory history) {
        this.sessions = sessions;
        this.history = history;
    }

    @GetMapping("/sessions")
    @RequiresPermission("access.session.view")
    @Operation(summary = "Every signed-in session, latest activity first")
    public ApiResponse<List<SessionView>> list() {
        return ApiResponse.of(sessions.all());
    }

    @DeleteMapping("/sessions/{id}")
    @RequiresPermission("access.session.revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "End someone's session; apps open there are signed out within 15 minutes")
    public void end(@PathVariable String id) {
        sessions.end(Callers.userId(), id);
    }

    @GetMapping("/sign-ins")
    @RequiresPermission("audit.sign_in.view")
    @Operation(summary = "Everyone's sign-ins, failed attempts and sign-outs, latest first (kept 180 days)")
    public ApiResponse<List<SignInView>> signIns(
            @QuerySpec(
                            sortable = {"occurredAt"},
                            defaultSort = "occurredAt,desc")
                    PageQuery query) {
        return ApiResponse.page(history.all(query.page(), query.size()));
    }
}
