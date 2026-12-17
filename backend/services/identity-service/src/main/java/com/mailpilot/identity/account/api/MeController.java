package com.mailpilot.identity.account.api;

import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.identity.account.application.AccessViews.SessionView;
import com.mailpilot.identity.account.application.AccessViews.SignInView;
import com.mailpilot.identity.account.application.AccountService;
import com.mailpilot.identity.account.application.AccountService.MeView;
import com.mailpilot.identity.account.application.SessionService;
import com.mailpilot.identity.account.application.SignInHistory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person's own account: no permission needed. */
@RestController
@RequestMapping("/api/v1/identity/me")
@Tag(name = "My account", description = "The signed-in person's profile, sign-ins and sessions")
public class MeController {

    private final AccountService accounts;
    private final SignInHistory history;
    private final SessionService sessions;

    public MeController(AccountService accounts, SignInHistory history, SessionService sessions) {
        this.accounts = accounts;
        this.history = history;
        this.sessions = sessions;
    }

    @GetMapping
    @Operation(summary = "Profile, roles and permissions of the signed-in user (current values, not the token's)")
    public ApiResponse<MeView> me() {
        return ApiResponse.of(accounts.me(Callers.userId()));
    }

    public record RenameRequest(@NotBlank @Size(max = 200) String name) {}

    @PutMapping
    @Operation(summary = "Change my name; the email I sign in with cannot change. Apps show it after the next renewal")
    public ApiResponse<MeView> rename(@Valid @RequestBody RenameRequest r) {
        return ApiResponse.of(accounts.rename(Callers.userId(), r.name()));
    }

    @GetMapping("/sign-ins")
    @Operation(summary = "Own sign-ins, failed attempts and sign-outs, latest first (kept 180 days)")
    public ApiResponse<List<SignInView>> signIns(
            @QuerySpec(
                            sortable = {"occurredAt"},
                            defaultSort = "occurredAt,desc")
                    PageQuery query) {
        return ApiResponse.page(history.own(Callers.userId(), query.page(), query.size()));
    }

    @GetMapping("/sessions")
    @Operation(summary = "Own sign-in sessions, latest activity first")
    public ApiResponse<List<SessionView>> sessions() {
        return ApiResponse.of(sessions.mine(Callers.userId()));
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "End one of the own sessions; apps open there are signed out within 15 minutes")
    public void endSession(@PathVariable String id) {
        sessions.endMine(Callers.userId(), id);
    }
}
