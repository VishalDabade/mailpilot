package com.mailpilot.identity.platformadmin.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.platformadmin.application.PlatformAdministration;
import com.mailpilot.identity.platformadmin.application.PlatformAdministration.PersonView;
import com.mailpilot.identity.platformadmin.application.PlatformAdministration.RoleOption;
import com.mailpilot.identity.platformadmin.application.PlatformAdministration.SignInView;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform console, identity side: platform users (module 1.4) and companies' people (1.2). */
@RestController
@RequestMapping("/api/v1/identity/admin")
public class PlatformAdminController {

    private final PlatformAdministration admin;

    public PlatformAdminController(PlatformAdministration admin) {
        this.admin = admin;
    }

    @GetMapping("/platform-roles")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<List<RoleOption>> roles() {
        return ApiResponse.of(admin.platformRoles());
    }

    @GetMapping("/platform-users")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<List<PersonView>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ApiResponse.page(admin.listPlatformUsers(search, status, pageable(page, size)));
    }

    @GetMapping("/platform-users/{id}")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<PersonView> get(@PathVariable UUID id) {
        return ApiResponse.of(admin.getPlatformUser(id));
    }

    @PostMapping("/platform-users")
    @RequiresPermission("platform.user.manage")
    public ResponseEntity<ApiResponse<PersonView>> invite(@RequestBody InviteRequest request) {
        PersonView created = admin.invitePlatformUser(request.email(), request.name(), request.role());
        return ResponseEntity.created(URI.create("/api/v1/identity/admin/platform-users/" + created.id()))
                .body(ApiResponse.of(created));
    }

    @PostMapping("/platform-users/{id}/invitation:resend")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<PersonView> resend(@PathVariable UUID id) {
        return ApiResponse.of(admin.resendInvitation(id));
    }

    @PutMapping("/platform-users/{id}/role")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<PersonView> changeRole(@PathVariable UUID id, @RequestBody RoleRequest request) {
        return ApiResponse.of(admin.changeRole(id, request.role()));
    }

    @PostMapping("/platform-users/{id}:deactivate")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<PersonView> deactivate(@PathVariable UUID id) {
        return ApiResponse.of(admin.deactivate(id));
    }

    @PostMapping("/platform-users/{id}:activate")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<PersonView> activate(@PathVariable UUID id) {
        return ApiResponse.of(admin.activate(id));
    }

    @GetMapping("/platform-sign-ins")
    @RequiresPermission("platform.user.manage")
    public ApiResponse<List<SignInView>> platformSignIns(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.of(admin.platformSignIns(limit));
    }

    @GetMapping("/tenants/{tenantId}/users")
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<List<PersonView>> tenantPeople(
            @PathVariable UUID tenantId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ApiResponse.page(admin.tenantPeople(tenantId, search, status, pageable(page, size)));
    }

    @GetMapping("/tenants/{tenantId}/sign-ins")
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<List<SignInView>> tenantSignIns(
            @PathVariable UUID tenantId, @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.of(admin.tenantSignIns(tenantId, limit));
    }

    private static PageRequest pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100));
    }

    public record InviteRequest(String email, String name, String role) {}

    public record RoleRequest(String role) {}
}
