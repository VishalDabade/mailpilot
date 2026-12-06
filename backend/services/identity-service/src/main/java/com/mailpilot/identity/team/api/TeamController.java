package com.mailpilot.identity.team.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.team.application.TeamService;
import com.mailpilot.identity.team.application.TeamService.MemberInput;
import com.mailpilot.identity.team.application.TeamService.TeamInput;
import com.mailpilot.identity.team.application.TeamService.TeamView;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Module 4.4 teams. */
@RestController
@RequestMapping("/api/v1/identity/teams")
public class TeamController {

    private final TeamService teams;

    public TeamController(TeamService teams) {
        this.teams = teams;
    }

    @GetMapping
    @RequiresPermission("team.view")
    public ApiResponse<List<TeamView>> list() {
        return ApiResponse.of(teams.list());
    }

    @PostMapping
    @RequiresPermission("team.manage")
    public ResponseEntity<ApiResponse<TeamView>> create(@Valid @RequestBody TeamRequest request) {
        TeamView created = teams.create(request.input());
        return ResponseEntity.created(URI.create("/api/v1/identity/teams/" + created.id()))
                .body(ApiResponse.of(created));
    }

    @PatchMapping("/{id}")
    @RequiresPermission("team.manage")
    public ApiResponse<TeamView> update(@PathVariable UUID id, @Valid @RequestBody TeamRequest request) {
        return ApiResponse.of(teams.update(id, request.input()));
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("team.manage")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        teams.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/members")
    @RequiresPermission("team.manage")
    public ApiResponse<TeamView> members(
            @PathVariable UUID id, @Valid @RequestBody List<@Valid MemberRequest> request) {
        return ApiResponse.of(teams.replaceMembers(
                id,
                request.stream()
                        .map(m -> new MemberInput(m.userId(), m.roleInTeam()))
                        .toList()));
    }

    public record TeamRequest(
            @NotBlank(message = "Enter a team name.") @Size(max = 100, message = "Use at most 100 characters.")
                    String name,
            @Size(max = 500, message = "Use at most 500 characters.") String description,
            UUID workspaceId,
            UUID ownerUserId) {

        TeamInput input() {
            return new TeamInput(name, description, workspaceId, ownerUserId);
        }
    }

    public record MemberRequest(@NotNull(message = "Choose a person.") UUID userId, String roleInTeam) {}
}
