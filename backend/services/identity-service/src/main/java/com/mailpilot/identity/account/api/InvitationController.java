package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.account.application.AccessViews.Invited;
import com.mailpilot.identity.account.application.UserAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Invitations are the only way into MailPilot: nobody registers themselves. */
@RestController
@RequestMapping("/api/v1/identity/invitations")
@Tag(name = "Invitations", description = "Invite people; they choose their password with a 72-hour link")
@RequiresPermission("access.user.invite")
public class InvitationController {

    private final UserAdminService users;

    public InvitationController(UserAdminService users) {
        this.users = users;
    }

    public record InviteRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 200) String name,
            @NotEmpty(message = "choose at least one role") @Size(max = 20) List<@NotNull UUID> roleIds) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "Invite a person with roles; they get an email with a 72-hour link to set their password",
            description = "The response also carries the link, for the admin to copy and share themselves")
    public ApiResponse<Invited> invite(@Valid @RequestBody InviteRequest r) {
        return ApiResponse.of(users.invite(Callers.current(), r.email(), r.name(), r.roleIds()));
    }

    @PostMapping("/{userId}/resend")
    @Operation(summary = "Send a new link to someone who has not accepted yet; older links stop working")
    public ApiResponse<Invited> resend(@PathVariable UUID userId) {
        return ApiResponse.of(users.newInvitationLink(Callers.current(), userId, true));
    }

    @PostMapping("/{userId}/link")
    @Operation(
            summary = "A new invitation link to copy and share yourself; nothing is emailed",
            description = "Older links, including an emailed one, stop working")
    public ApiResponse<Invited> link(@PathVariable UUID userId) {
        return ApiResponse.of(users.newInvitationLink(Callers.current(), userId, false));
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Withdraw an invitation that was not accepted; the address can be invited again")
    public void cancel(@PathVariable UUID userId) {
        users.cancelInvitation(Callers.current(), userId);
    }
}
