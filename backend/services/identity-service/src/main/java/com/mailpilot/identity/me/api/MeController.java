package com.mailpilot.identity.me.api;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.account.application.AccountDirectory;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/v1/identity/me}: the signed-in user, for the app shell (plan 10.2). */
@RestController
@RequestMapping("/api/v1/identity")
public class MeController {

    private final AccountDirectory accounts;

    public MeController(AccountDirectory accounts) {
        this.accounts = accounts;
    }

    public record MeView(
            UUID id,
            String email,
            String name,
            String userType,
            UUID tenantId,
            String locale,
            String timeZone,
            Instant lastLoginAt,
            Set<String> roles,
            Set<String> permissions,
            Set<String> permissionScopes,
            List<UUID> workspaceIds) {}

    @GetMapping("/me")
    public ApiResponse<MeView> me() {
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        AccountDirectory.AccountView account = accounts.get(me.userId());
        return ApiResponse.of(new MeView(
                account.id(),
                account.email(),
                account.name(),
                me.userType().name(),
                me.tenantId(),
                account.locale(),
                account.timeZone(),
                account.lastLoginAt(),
                me.roles(),
                me.permissions(),
                me.permissionScopes(),
                me.workspaceIds().stream().sorted().toList()));
    }
}
