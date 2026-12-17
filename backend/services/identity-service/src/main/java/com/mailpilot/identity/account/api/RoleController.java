package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.account.application.AccessViews.PermissionView;
import com.mailpilot.identity.account.application.AccessViews.RoleView;
import com.mailpilot.identity.account.application.RoleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Roles, their permissions, and the permission catalog with its on/off switches. */
@RestController
@RequestMapping("/api/v1/identity")
@Tag(name = "Roles", description = "Roles, the permissions they grant, and the permission catalog")
public class RoleController {

    private final RoleService roles;

    public RoleController(RoleService roles) {
        this.roles = roles;
    }

    /** Inviting and assigning need the roles to choose from, so those permissions may read them too. */
    @GetMapping("/roles")
    @RequiresPermission({"access.role.view", "access.user.invite", "access.role.assign"})
    @Operation(summary = "Every role with its permissions and number of users")
    public ApiResponse<List<RoleView>> roles() {
        return ApiResponse.of(roles.list());
    }

    @GetMapping("/roles/{id}")
    @RequiresPermission("access.role.view")
    @Operation(summary = "A role with its permissions, number of users and version")
    public ApiResponse<RoleView> role(@PathVariable UUID id) {
        return ApiResponse.of(roles.get(id));
    }

    /**
     * @param permissions permission code → ALL or OWN
     */
    public record RoleRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            @NotNull Map<@NotBlank String, @NotNull @Pattern(regexp = "ALL|OWN") String> permissions) {}

    public record RoleUpdateRequest(
            @NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            @NotNull Map<@NotBlank String, @NotNull @Pattern(regexp = "ALL|OWN") String> permissions) {}

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("access.role.create")
    @Operation(summary = "Create a custom role; you can only give permissions you have yourself")
    public ApiResponse<RoleView> create(@Valid @RequestBody RoleRequest r) {
        return ApiResponse.of(roles.create(Callers.current(), r.name(), r.description(), r.permissions()));
    }

    @PutMapping("/roles/{id}")
    @RequiresPermission("access.role.update")
    @Operation(summary = "Change a custom role; default roles cannot be changed")
    public ApiResponse<RoleView> update(@PathVariable UUID id, @Valid @RequestBody RoleUpdateRequest r) {
        return ApiResponse.of(
                roles.update(Callers.current(), id, r.version(), r.name(), r.description(), r.permissions()));
    }

    @DeleteMapping("/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("access.role.delete")
    @Operation(summary = "Delete a custom role that nobody holds")
    public void delete(@PathVariable UUID id) {
        roles.delete(Callers.current(), id);
    }

    /** The role editor needs the catalog too. */
    @GetMapping("/permissions")
    @RequiresPermission({"access.permission.view", "access.role.view", "access.user_permission.view"})
    @Operation(summary = "The permission catalog in display order, with each permission's status")
    public ApiResponse<List<PermissionView>> permissions() {
        return ApiResponse.of(roles.permissions());
    }

    public record StatusRequest(@NotNull @Pattern(regexp = "ACTIVE|INACTIVE") String status) {}

    @PutMapping("/permissions/{code}/status")
    @RequiresPermission("access.permission.update")
    @Operation(summary = "Switch a permission on or off for everyone, Super Admin included")
    public ApiResponse<PermissionView> status(@PathVariable String code, @Valid @RequestBody StatusRequest r) {
        return ApiResponse.of(roles.changeStatus(Callers.current(), code, r.status()));
    }
}
