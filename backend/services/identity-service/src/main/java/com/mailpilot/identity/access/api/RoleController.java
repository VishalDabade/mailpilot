package com.mailpilot.identity.access.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.access.application.AccessAdministration;
import com.mailpilot.identity.access.application.AccessAdministration.GrantView;
import com.mailpilot.identity.access.application.AccessAdministration.PermissionGroup;
import com.mailpilot.identity.access.application.AccessAdministration.RoleInput;
import com.mailpilot.identity.access.application.AccessAdministration.RoleView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Module 4.2 roles and the permission catalogue. */
@RestController
@RequestMapping("/api/v1/identity")
public class RoleController {

    private final AccessAdministration access;

    public RoleController(AccessAdministration access) {
        this.access = access;
    }

    @GetMapping("/roles")
    @RequiresPermission("role.view")
    public ApiResponse<List<RoleView>> list() {
        return ApiResponse.of(access.listRoles());
    }

    @GetMapping("/permissions")
    @RequiresPermission("role.view")
    public ApiResponse<List<PermissionGroup>> permissions() {
        return ApiResponse.of(access.permissionGroups());
    }

    @PostMapping("/roles")
    @RequiresPermission("role.manage")
    public ResponseEntity<ApiResponse<RoleView>> create(@Valid @RequestBody RoleRequest request) {
        RoleView created = access.createRole(request.input());
        return ResponseEntity.created(URI.create("/api/v1/identity/roles/" + created.id()))
                .body(ApiResponse.of(created));
    }

    @PatchMapping("/roles/{id}")
    @RequiresPermission("role.manage")
    public ApiResponse<RoleView> update(@PathVariable UUID id, @Valid @RequestBody RoleRequest request) {
        return ApiResponse.of(access.updateRole(id, request.input()));
    }

    @DeleteMapping("/roles/{id}")
    @RequiresPermission("role.manage")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        access.deleteRole(id);
        return ResponseEntity.noContent().build();
    }

    public record GrantRequest(@NotBlank String permission, @NotBlank String scope) {}

    public record RoleRequest(
            @NotBlank(message = "Enter a role name.") @Size(max = 100, message = "Use at most 100 characters.")
                    String name,
            @Size(max = 500, message = "Use at most 500 characters.") String description,
            @NotNull(message = "Choose the permissions.") List<@Valid GrantRequest> grants) {

        RoleInput input() {
            return new RoleInput(
                    name,
                    description,
                    grants.stream()
                            .map(g -> new GrantView(g.permission(), g.scope()))
                            .toList());
        }
    }
}
