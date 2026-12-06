package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.access.application.AccessAdministration;
import com.mailpilot.identity.access.application.AccessAdministration.AssignmentInput;
import com.mailpilot.identity.access.application.AccessAdministration.AssignmentView;
import com.mailpilot.identity.account.application.UserAdministration;
import com.mailpilot.identity.account.application.UserAdministration.InviteInput;
import com.mailpilot.identity.account.application.UserAdministration.UserView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 4.1 people of the company, their invitations and role assignments. */
@RestController
@RequestMapping("/api/v1/identity")
public class UserController {

    private final UserAdministration users;
    private final AccessAdministration access;

    public UserController(UserAdministration users, AccessAdministration access) {
        this.users = users;
        this.access = access;
    }

    @GetMapping("/users")
    @RequiresPermission("user.view")
    public ApiResponse<List<UserView>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100), Sort.by("name", "email"));
        return ApiResponse.page(users.list(search, status, request));
    }

    @GetMapping("/users/{id}")
    @RequiresPermission("user.view")
    public ApiResponse<UserView> get(@PathVariable UUID id) {
        return ApiResponse.of(users.get(id));
    }

    @PatchMapping("/users/{id}")
    @RequiresPermission("user.manage")
    public ApiResponse<UserView> rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest request) {
        return ApiResponse.of(users.rename(id, request.name()));
    }

    @PostMapping("/users/{id}:deactivate")
    @RequiresPermission("user.manage")
    public ApiResponse<UserView> deactivate(@PathVariable UUID id) {
        return ApiResponse.of(users.deactivate(id));
    }

    @PostMapping("/users/{id}:activate")
    @RequiresPermission("user.manage")
    public ApiResponse<UserView> activate(@PathVariable UUID id) {
        return ApiResponse.of(users.activate(id));
    }

    @PostMapping("/users/{id}/mfa:reset")
    @RequiresPermission("user.manage")
    public ApiResponse<UserView> resetMfa(@PathVariable UUID id) {
        return ApiResponse.of(users.resetMfa(id));
    }

    @PutMapping("/users/{id}/role-assignments")
    @RequiresPermission("role.manage")
    public ApiResponse<List<AssignmentView>> replaceAssignments(
            @PathVariable UUID id, @Valid @RequestBody List<@Valid AssignmentRequest> request) {
        return ApiResponse.of(access.replaceAssignments(
                id, request.stream().map(AssignmentRequest::input).toList()));
    }

    @PostMapping("/invitations")
    @RequiresPermission("user.manage")
    public ResponseEntity<ApiResponse<UserView>> invite(@Valid @RequestBody InviteRequest request) {
        UserView invited = users.invite(new InviteInput(
                request.email(),
                request.name(),
                request.roles() == null
                        ? List.of()
                        : request.roles().stream().map(AssignmentRequest::input).toList()));
        return ResponseEntity.created(URI.create("/api/v1/identity/users/" + invited.id()))
                .body(ApiResponse.of(invited));
    }

    @PostMapping("/invitations/{userId}:resend")
    @RequiresPermission("user.manage")
    public ApiResponse<UserView> resend(@PathVariable UUID userId) {
        return ApiResponse.of(users.resendInvitation(userId));
    }

    @PostMapping("/invitations/{userId}:revoke")
    @RequiresPermission("user.manage")
    public ResponseEntity<Void> revoke(@PathVariable UUID userId) {
        users.revokeInvitation(userId);
        return ResponseEntity.noContent().build();
    }

    public record RenameRequest(
            @NotBlank(message = "Enter a name.") @Size(max = 120, message = "Use at most 120 characters.")
                    String name) {}

    public record AssignmentRequest(
            @NotNull(message = "Choose a role.") UUID roleId, UUID workspaceId, Instant expiresAt) {
        AssignmentInput input() {
            return new AssignmentInput(roleId, workspaceId, expiresAt);
        }
    }

    public record InviteRequest(
            @NotBlank(message = "Enter an email address.")
                    @Email(message = "Enter a valid email address.")
                    @Size(max = 254, message = "Use at most 254 characters.")
                    String email,
            @NotBlank(message = "Enter a name.") @Size(max = 120, message = "Use at most 120 characters.") String name,
            List<@Valid AssignmentRequest> roles) {}
}
