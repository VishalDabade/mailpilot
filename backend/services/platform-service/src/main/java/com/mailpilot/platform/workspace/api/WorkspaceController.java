package com.mailpilot.platform.workspace.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.platform.workspace.application.WorkspaceService;
import com.mailpilot.platform.workspace.application.WorkspaceService.WorkspaceInput;
import com.mailpilot.platform.workspace.application.WorkspaceService.WorkspaceView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.DateTimeException;
import java.time.ZoneId;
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

/** Module 2.2 workspaces. */
@RestController
@RequestMapping("/api/v1/platform/workspaces")
public class WorkspaceController {

    private final WorkspaceService workspaces;

    public WorkspaceController(WorkspaceService workspaces) {
        this.workspaces = workspaces;
    }

    @GetMapping
    @RequiresPermission("workspace.view")
    public ApiResponse<List<WorkspaceView>> list() {
        return ApiResponse.of(workspaces.list());
    }

    @PostMapping
    @RequiresPermission("workspace.manage")
    public ResponseEntity<ApiResponse<WorkspaceView>> create(@Valid @RequestBody WorkspaceRequest request) {
        WorkspaceView created = workspaces.create(request.input());
        return ResponseEntity.created(URI.create("/api/v1/platform/workspaces/" + created.id()))
                .body(ApiResponse.of(created));
    }

    @PatchMapping("/{id}")
    @RequiresPermission("workspace.manage")
    public ApiResponse<WorkspaceView> update(@PathVariable UUID id, @Valid @RequestBody WorkspaceRequest request) {
        return ApiResponse.of(workspaces.update(id, request.input()));
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("workspace.manage")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        workspaces.delete(id);
        return ResponseEntity.noContent().build();
    }

    public record WorkspaceRequest(
            @NotBlank(message = "Enter a workspace name.") @Size(max = 120, message = "Use at most 120 characters.")
                    String name,
            @NotBlank(message = "Choose a time zone.") @Size(max = 64) String timeZone,
            @NotBlank(message = "Choose a language.")
                    @Pattern(regexp = "^[a-z]{2}(-[A-Z]{2})?$", message = "Use a language code such as en or en-US.")
                    String locale) {

        WorkspaceInput input() {
            try {
                ZoneId.of(timeZone);
            } catch (DateTimeException e) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Choose a valid time zone.");
            }
            return new WorkspaceInput(name, timeZone, locale);
        }
    }
}
