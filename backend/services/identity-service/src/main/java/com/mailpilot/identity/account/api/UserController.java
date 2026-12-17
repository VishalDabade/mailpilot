package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.identity.account.application.AccessViews.SignInView;
import com.mailpilot.identity.account.application.AccessViews.UserAccessView;
import com.mailpilot.identity.account.application.AccessViews.UserDetail;
import com.mailpilot.identity.account.application.AccessViews.UserSummary;
import com.mailpilot.identity.account.application.SignInHistory;
import com.mailpilot.identity.account.application.UserAccessService;
import com.mailpilot.identity.account.application.UserAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admins look after the users of the organization. New users come only by invitation. */
@RestController
@RequestMapping("/api/v1/identity/users")
@Tag(name = "Users", description = "People who can sign in to MailPilot")
public class UserController {

    private final UserAdminService users;
    private final SignInHistory history;
    private final UserAccessService access;

    public UserController(UserAdminService users, SignInHistory history, UserAccessService access) {
        this.users = users;
        this.history = history;
        this.access = access;
    }

    @GetMapping
    @RequiresPermission("access.user.view")
    @Operation(summary = "List users. Filters: status, roleId (eq/in); q searches name and email")
    public ApiResponse<List<UserSummary>> list(
            @QuerySpec(
                            sortable = {"name", "email", "status", "createdAt", "lastLoginAt"},
                            filterable = {"status", "roleId"},
                            defaultSort = "name,asc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(users.list(query));
    }

    @GetMapping("/{id}")
    @RequiresPermission("access.user.view")
    @Operation(summary = "A user with roles, effective permissions and version")
    public ApiResponse<UserDetail> get(@PathVariable UUID id) {
        return ApiResponse.of(users.get(id));
    }

    /** @param version the version from the last GET; a stale one is rejected with 409 */
    public record UpdateUserRequest(@NotNull @PositiveOrZero Long version, @NotBlank @Size(max = 200) String name) {}

    @PutMapping("/{id}")
    @RequiresPermission("access.user.update")
    @Operation(summary = "Change the user's name")
    public ApiResponse<UserDetail> update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest r) {
        return ApiResponse.of(users.rename(Callers.current(), id, r.version(), r.name()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission("access.user.deactivate")
    @Operation(summary = "Stop the user from signing in; their sessions end, apps sign out within 15 minutes")
    public ApiResponse<UserDetail> deactivate(@PathVariable UUID id) {
        return ApiResponse.of(users.deactivate(Callers.current(), id));
    }

    @PostMapping("/{id}/reactivate")
    @RequiresPermission("access.user.deactivate")
    @Operation(summary = "Allow a deactivated user to sign in again")
    public ApiResponse<UserDetail> reactivate(@PathVariable UUID id) {
        return ApiResponse.of(users.reactivate(Callers.current(), id));
    }

    @PostMapping("/{id}/unlock")
    @RequiresPermission("access.user.update")
    @Operation(summary = "Lift a lockout caused by repeated wrong passwords")
    public ApiResponse<UserDetail> unlock(@PathVariable UUID id) {
        return ApiResponse.of(users.unlock(Callers.current(), id));
    }

    @GetMapping("/{id}/sign-ins")
    @RequiresPermission("audit.sign_in.view")
    @Operation(summary = "A user's sign-ins, failed attempts and sign-outs, latest first")
    public ApiResponse<List<SignInView>> signIns(
            @PathVariable UUID id,
            @QuerySpec(
                            sortable = {"occurredAt"},
                            defaultSort = "occurredAt,desc")
                    PageQuery query) {
        return ApiResponse.page(history.of(id, query.page(), query.size()));
    }

    public record RolesRequest(
            @NotNull @PositiveOrZero Long version, @NotNull @Size(min = 1, max = 20) Set<UUID> roleIds) {}

    @PutMapping("/{id}/roles")
    @RequiresPermission("access.role.assign")
    @Operation(summary = "Replace the user's roles; you can only give roles whose permissions you have")
    public ApiResponse<UserAccessView> roles(@PathVariable UUID id, @Valid @RequestBody RolesRequest r) {
        return ApiResponse.of(access.assignRoles(Callers.current(), id, r.version(), r.roleIds()));
    }

    @GetMapping("/{id}/permissions")
    @RequiresPermission("access.user_permission.view")
    @Operation(summary = "The user's roles, exceptions (GRANT/DENY) and resulting access")
    public ApiResponse<UserAccessView> permissions(@PathVariable UUID id) {
        return ApiResponse.of(access.get(id));
    }

    /** @param scope ALL or OWN for a GRANT; ignored for a DENY */
    public record OverrideItem(
            @NotBlank @Size(max = 100) String permission,
            @NotNull @Pattern(regexp = "GRANT|DENY") String effect,
            @Pattern(regexp = "ALL|OWN") String scope) {}

    public record OverridesRequest(
            @NotNull @PositiveOrZero Long version,
            @NotNull @Size(max = 200) List<@Valid @NotNull OverrideItem> overrides) {}

    @PutMapping("/{id}/permissions")
    @RequiresPermission("access.user_permission.assign")
    @Operation(summary = "Replace the user's exceptions: GRANT adds a permission (in a scope), DENY takes it away")
    public ApiResponse<UserAccessView> setPermissions(@PathVariable UUID id, @Valid @RequestBody OverridesRequest r) {
        return ApiResponse.of(access.setOverrides(
                Callers.current(),
                id,
                r.version(),
                r.overrides().stream()
                        .map(o -> new UserAccessService.OverrideRequest(o.permission(), o.effect(), o.scope()))
                        .toList()));
    }
}
