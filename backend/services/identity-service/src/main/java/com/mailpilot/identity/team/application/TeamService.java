package com.mailpilot.identity.team.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.team.domain.Team;
import com.mailpilot.identity.team.domain.TeamRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Teams of the caller's company and their members (module 4.4). */
@Service
public class TeamService {

    public static final String MEMBER = "MEMBER";
    public static final String LEAD = "LEAD";

    private final TeamRepository teams;
    private final UserAccountRepository accounts;
    private final AuditRecorder audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    public TeamService(
            TeamRepository teams, UserAccountRepository accounts, AuditRecorder audit, JdbcClient jdbc, Clock clock) {
        this.teams = teams;
        this.accounts = accounts;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record MemberView(UUID userId, String name, String email, String roleInTeam) {}

    public record TeamView(
            UUID id,
            String name,
            String description,
            UUID workspaceId,
            UUID ownerUserId,
            List<MemberView> members,
            Long version) {}

    public record TeamInput(String name, String description, UUID workspaceId, UUID ownerUserId) {}

    public record MemberInput(UUID userId, String roleInTeam) {}

    @Transactional(readOnly = true)
    public List<TeamView> list() {
        Map<UUID, List<MemberView>> members = members(null);
        return teams.findByDeletedAtIsNullOrderByNameAsc().stream()
                .map(t -> view(t, members.getOrDefault(t.getId(), List.of())))
                .toList();
    }

    @Transactional
    public TeamView create(TeamInput input) {
        String name = input.name().strip();
        if (teams.existsByNameIgnoreCaseAndDeletedAtIsNull(name)) {
            throw new ConflictException(ErrorCodes.DUPLICATE, "A team with this name already exists.");
        }
        requirePerson(input.ownerUserId());
        Team team = teams.saveAndFlush(new Team(name, input.description(), input.workspaceId(), input.ownerUserId()));
        audit.record("identity.team.created", "Team", team.getId(), Map.of("name", team.getName()));
        return view(team, List.of());
    }

    @Transactional
    public TeamView update(UUID id, TeamInput input) {
        Team team = find(id);
        String name = input.name().strip();
        if (!name.equalsIgnoreCase(team.getName()) && teams.existsByNameIgnoreCaseAndDeletedAtIsNull(name)) {
            throw new ConflictException(ErrorCodes.DUPLICATE, "A team with this name already exists.");
        }
        requirePerson(input.ownerUserId());
        team.update(name, input.description(), input.workspaceId(), input.ownerUserId());
        teams.flush();
        audit.record("identity.team.updated", "Team", id, Map.of("name", team.getName()));
        return view(team, members(id).getOrDefault(id, List.of()));
    }

    @Transactional
    public void delete(UUID id) {
        Team team = find(id);
        jdbc.sql("DELETE FROM team_member WHERE tenant_id = ? AND team_id = ?")
                .params(UuidBytes.toBytes(TenantContext.requireTenantId()), UuidBytes.toBytes(id))
                .update();
        team.delete(clock.instant());
        audit.record("identity.team.deleted", "Team", id, Map.of("name", team.getName()));
    }

    /** Replaces the members of a team; people must belong to the company. */
    @Transactional
    public TeamView replaceMembers(UUID id, List<MemberInput> input) {
        Team team = find(id);
        UUID tenantId = TenantContext.requireTenantId();
        Map<UUID, String> wanted = new LinkedHashMap<>();
        for (MemberInput m : input == null ? List.<MemberInput>of() : input) {
            requirePerson(Objects.requireNonNull(m.userId(), "userId"));
            String role = m.roleInTeam() == null ? MEMBER : m.roleInTeam();
            if (!MEMBER.equals(role) && !LEAD.equals(role)) {
                throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Team role must be MEMBER or LEAD.");
            }
            wanted.put(m.userId(), role);
        }
        jdbc.sql("DELETE FROM team_member WHERE tenant_id = ? AND team_id = ?")
                .params(UuidBytes.toBytes(tenantId), UuidBytes.toBytes(id))
                .update();
        Instant now = clock.instant();
        wanted.forEach((userId, role) -> jdbc.sql(
                        "INSERT INTO team_member (team_id, tenant_id, user_id, role_in_team, added_at) VALUES (?, ?, ?, ?, ?)")
                .params(
                        UuidBytes.toBytes(id),
                        UuidBytes.toBytes(tenantId),
                        UuidBytes.toBytes(userId),
                        role,
                        Timestamp.from(now))
                .update());
        audit.record("identity.team.members_changed", "Team", id, Map.of("members", wanted.size()));
        return view(team, members(id).getOrDefault(id, List.of()));
    }

    private Map<UUID, List<MemberView>> members(UUID teamId) {
        UUID tenantId = TenantContext.requireTenantId();
        String sql =
                """
                SELECT m.team_id, m.user_id, u.name, u.email, m.role_in_team FROM team_member m
                JOIN user_account u ON u.id = m.user_id
                WHERE m.tenant_id = ?"""
                        + (teamId == null ? "" : " AND m.team_id = ?") + " ORDER BY u.name";
        var statement = jdbc.sql(sql).param(UuidBytes.toBytes(tenantId));
        if (teamId != null) {
            statement = statement.param(UuidBytes.toBytes(teamId));
        }
        Map<UUID, List<MemberView>> byTeam = new LinkedHashMap<>();
        statement
                .query((rs, i) -> {
                    byTeam.computeIfAbsent(UuidBytes.fromBytes(rs.getBytes(1)), k -> new ArrayList<>())
                            .add(new MemberView(
                                    UuidBytes.fromBytes(rs.getBytes(2)),
                                    rs.getString(3),
                                    rs.getString(4),
                                    rs.getString(5)));
                    return null;
                })
                .list();
        return byTeam;
    }

    private void requirePerson(UUID userId) {
        if (userId != null
                && accounts.findInTenant(TenantContext.requireTenantId(), userId)
                        .isEmpty()) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Unknown person.");
        }
    }

    private Team find(UUID id) {
        return teams.findById(id)
                .filter(t -> !t.isDeleted())
                .orElseThrow(() -> new NotFoundException("Team not found."));
    }

    private static TeamView view(Team t, List<MemberView> members) {
        return new TeamView(
                t.getId(),
                t.getName(),
                t.getDescription(),
                t.getWorkspaceId(),
                t.getOwnerUserId(),
                members,
                t.getVersion());
    }
}
