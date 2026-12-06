package com.mailpilot.identity.platformadmin.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.access.domain.Role;
import com.mailpilot.identity.access.domain.RoleAssignment;
import com.mailpilot.identity.access.domain.RoleAssignmentRepository;
import com.mailpilot.identity.access.domain.RoleRepository;
import com.mailpilot.identity.account.application.InvitationService;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.mfa.application.MfaService;
import com.mailpilot.identity.session.application.SessionRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The platform console's view of identity (modules 1.2 and 1.4): MailPilot's own staff (platform
 * users, no company) and, read-only, the people and sign-ins of any company.
 */
@Service
public class PlatformAdministration {

    static final Set<String> PLATFORM_ROLES =
            Set.of(SystemRoles.PLATFORM_SUPER_ADMIN, SystemRoles.PLATFORM_OPERATOR, SystemRoles.PLATFORM_FINANCE);

    private final UserAccountRepository accounts;
    private final RoleRepository roles;
    private final RoleAssignmentRepository assignments;
    private final InvitationService invitations;
    private final MfaService mfa;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final SessionRegistry sessions;

    public PlatformAdministration(
            UserAccountRepository accounts,
            RoleRepository roles,
            RoleAssignmentRepository assignments,
            InvitationService invitations,
            MfaService mfa,
            OutboxEventPublisher events,
            AuditRecorder audit,
            JdbcClient jdbc,
            Clock clock,
            SessionRegistry sessions) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.roles = roles;
        this.assignments = assignments;
        this.invitations = invitations;
        this.mfa = mfa;
        this.events = events;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record RoleOption(String code, String name, String description) {}

    public record PersonView(
            UUID id,
            String name,
            String email,
            String status,
            Instant lastLoginAt,
            Instant invitedAt,
            List<String> roles,
            boolean mfaEnabled,
            Long version) {}

    public record SignInView(
            String outcome, String ip, String userAgent, Instant occurredAt, UUID userId, String name) {}

    // ---- platform users ------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<RoleOption> platformRoles() {
        return roles.findSystemRoles().stream()
                .filter(r -> PLATFORM_ROLES.contains(r.getCode()))
                .sorted(Comparator.comparingInt(r -> SystemRoles.order(r.getCode())))
                .map(r -> new RoleOption(r.getCode(), r.getName(), r.getDescription()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<PersonView> listPlatformUsers(String search, String status, Pageable page) {
        Page<UserAccount> found = accounts.findPlatformUsers(statusFilter(status), like(search), page);
        Set<UUID> withMfa = mfa.enabledAmong(found.map(UserAccount::getId).getContent());
        return found.map(u -> platformView(u, withMfa.contains(u.getId())));
    }

    @Transactional(readOnly = true)
    public PersonView getPlatformUser(UUID id) {
        return platformView(platformUser(id));
    }

    @Transactional
    public PersonView invitePlatformUser(String email, String name, String roleCode) {
        if (email == null || email.isBlank() || email.length() > 254 || !email.contains("@")) {
            throw invalid("Enter a valid email address.");
        }
        if (name == null || name.isBlank() || name.strip().length() > 120) {
            throw invalid("Enter a name of up to 120 characters.");
        }
        Role role = platformRole(roleCode);
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        String duplicate = "This email can't be invited. It may already belong to a MailPilot account.";
        if (accounts.findActiveByEmail(UserAccount.normalize(email)).isPresent()) {
            throw new ConflictException(ErrorCodes.DUPLICATE, duplicate);
        }
        UserAccount user = UserAccount.platformUser(email, name, UserStatus.INVITED);
        try {
            accounts.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(ErrorCodes.DUPLICATE, duplicate);
        }
        assignments.save(new RoleAssignment(null, user.getId(), role, null, null, me.userId()));
        invitations.issue(user, me.userId(), me.name());
        audit.record(
                "identity.platform_user.invited",
                "UserAccount",
                user.getId(),
                Map.of("email", user.getEmail(), "role", role.getCode()));
        return platformView(user);
    }

    @Transactional
    public PersonView resendInvitation(UUID id) {
        UserAccount user = platformUser(id);
        if (user.getStatus() != UserStatus.INVITED) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "This person has already joined.");
        }
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        invitations.issue(user, me.userId(), me.name());
        audit.record("identity.platform_user.invitation_resent", "UserAccount", id, Map.of());
        return platformView(user);
    }

    /** Platform users hold exactly one platform role. */
    @Transactional
    public PersonView changeRole(UUID id, String roleCode) {
        UserAccount user = platformUser(id);
        Role role = platformRole(roleCode);
        List<RoleAssignment> current = assignments.findByTenantIdIsNullAndUserId(id);
        if (current.size() == 1 && current.getFirst().getRole().getCode().equals(role.getCode())) {
            return platformView(user);
        }
        boolean wasSuperAdmin = current.stream().anyMatch(a -> isSuperAdmin(a.getRole()));
        if (wasSuperAdmin && !SystemRoles.PLATFORM_SUPER_ADMIN.equals(role.getCode())) {
            requireAnotherSuperAdmin(id);
        }
        String before = current.stream()
                .map(a -> a.getRole().getCode())
                .sorted()
                .findFirst()
                .orElse(null);
        assignments.deleteAll(current);
        assignments.flush();
        assignments.save(new RoleAssignment(
                null, id, role, null, null, MailPilotSecurity.currentUser().userId()));
        Map<String, Object> change = new java.util.HashMap<>();
        change.put("from", before);
        change.put("to", role.getCode());
        audit.record("identity.platform_user.role_changed", "UserAccount", id, Map.of("role", change));
        return platformView(user);
    }

    @Transactional
    public PersonView deactivate(UUID id) {
        if (MailPilotSecurity.currentUser().userId().equals(id)) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "You cannot deactivate yourself.");
        }
        UserAccount user = platformUser(id);
        if (user.getStatus() == UserStatus.DISABLED) {
            return platformView(user);
        }
        if (assignments.findByTenantIdIsNullAndUserId(id).stream().anyMatch(a -> isSuperAdmin(a.getRole()))) {
            requireAnotherSuperAdmin(id);
        }
        if (user.getStatus() == UserStatus.INVITED) {
            invitations.revokeOpen(id);
        }
        user.setStatus(UserStatus.DISABLED);
        accounts.flush();
        sessions.endAll(id, SessionRegistry.DEACTIVATED);
        statusChanged(user, "identity.platform_user.deactivated");
        return platformView(user);
    }

    @Transactional
    public PersonView activate(UUID id) {
        UserAccount user = platformUser(id);
        if (user.getStatus() != UserStatus.DISABLED) {
            return platformView(user);
        }
        user.setStatus(user.getPasswordHash() == null ? UserStatus.INVITED : UserStatus.ACTIVE);
        accounts.flush();
        statusChanged(user, "identity.platform_user.activated");
        return platformView(user);
    }

    /** Sign-ins of platform users, newest first. */
    @Transactional(readOnly = true)
    public List<SignInView> platformSignIns(int limit) {
        return jdbc.sql(
                        """
                SELECT e.outcome, e.ip, e.user_agent, e.occurred_at, e.user_id, u.name
                FROM sign_in_event e JOIN user_account u ON u.id = e.user_id
                WHERE e.tenant_id IS NULL AND u.tenant_id IS NULL AND u.user_type = 'PLATFORM'
                ORDER BY e.occurred_at DESC LIMIT ?""")
                .param(Math.clamp(limit, 1, 200))
                .query((rs, i) -> signIn(rs))
                .list();
    }

    // ---- companies, read-only ------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<PersonView> tenantPeople(UUID tenantId, String search, String status, Pageable page) {
        Page<UserAccount> found = accounts.findInTenant(tenantId, statusFilter(status), like(search), page);
        Set<UUID> withMfa = mfa.enabledAmong(found.map(UserAccount::getId).getContent());
        return found.map(u -> new PersonView(
                u.getId(),
                u.getName(),
                u.getEmail(),
                u.getStatus().name(),
                u.getLastLoginAt(),
                null,
                assignments.findByTenantIdAndUserId(tenantId, u.getId()).stream()
                        .map(a -> a.getRole().getName())
                        .distinct()
                        .sorted()
                        .toList(),
                withMfa.contains(u.getId()),
                u.getVersion()));
    }

    @Transactional(readOnly = true)
    public List<SignInView> tenantSignIns(UUID tenantId, int limit) {
        return jdbc.sql(
                        """
                SELECT e.outcome, e.ip, e.user_agent, e.occurred_at, e.user_id, u.name
                FROM sign_in_event e LEFT JOIN user_account u ON u.id = e.user_id
                WHERE e.tenant_id = ?
                ORDER BY e.occurred_at DESC LIMIT ?""")
                .params(UuidBytes.toBytes(tenantId), Math.clamp(limit, 1, 200))
                .query((rs, i) -> signIn(rs))
                .list();
    }

    // ---- internals -----------------------------------------------------------------------------------

    private UserAccount platformUser(UUID id) {
        return accounts.findPlatformUser(id).orElseThrow(() -> new NotFoundException("Platform user not found."));
    }

    private Role platformRole(String code) {
        if (code == null || !PLATFORM_ROLES.contains(code)) {
            throw invalid("Choose a platform role.");
        }
        return roles.findSystemRole(code).orElseThrow(() -> invalid("Choose a platform role."));
    }

    private static boolean isSuperAdmin(Role role) {
        return role.getTenantId() == null && SystemRoles.PLATFORM_SUPER_ADMIN.equals(role.getCode());
    }

    /** The platform must keep at least one active super admin. */
    private void requireAnotherSuperAdmin(UUID leaving) {
        long others = jdbc.sql(
                        """
                SELECT COUNT(DISTINCT a.user_id) FROM role_assignment a
                JOIN role r ON r.id = a.role_id
                JOIN user_account u ON u.id = a.user_id
                WHERE a.tenant_id IS NULL AND r.tenant_id IS NULL AND r.code = ?
                  AND u.status = 'ACTIVE' AND u.deleted_at IS NULL AND a.user_id <> ?""")
                .params(SystemRoles.PLATFORM_SUPER_ADMIN, UuidBytes.toBytes(leaving))
                .query(Long.class)
                .single();
        if (others == 0) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION, "MailPilot needs at least one active platform super admin.");
        }
    }

    private void statusChanged(UserAccount user, String action) {
        audit.record(
                action,
                "UserAccount",
                user.getId(),
                Map.of("status", user.getStatus().name()));
        events.publish(
                IdentityEvents.USER_STATUS_CHANGED,
                1,
                "UserAccount",
                user.getId(),
                Map.of(
                        "userId",
                        user.getId().toString(),
                        "status",
                        user.getStatus().name()));
    }

    private PersonView platformView(UserAccount u) {
        return platformView(u, mfa.isEnabled(u.getId()));
    }

    private PersonView platformView(UserAccount u, boolean mfaEnabled) {
        Instant invitedAt = u.getStatus() == UserStatus.INVITED
                ? invitations.lastSent(u.getId()).orElse(null)
                : null;
        Instant now = clock.instant();
        List<String> roleCodes = assignments.findByTenantIdIsNullAndUserId(u.getId()).stream()
                .filter(a -> a.isActive(now))
                .map(a -> a.getRole().getCode())
                .sorted(Comparator.comparingInt(SystemRoles::order))
                .toList();
        return new PersonView(
                u.getId(),
                u.getName(),
                u.getEmail(),
                u.getStatus().name(),
                u.getLastLoginAt(),
                invitedAt,
                roleCodes,
                mfaEnabled,
                u.getVersion());
    }

    private static SignInView signIn(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp at = rs.getTimestamp(4);
        return new SignInView(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                at == null ? null : at.toInstant(),
                rs.getBytes(5) == null ? null : UuidBytes.fromBytes(rs.getBytes(5)),
                rs.getString(6));
    }

    private static UserStatus statusFilter(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return UserStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw invalid("Unknown status: " + status);
        }
    }

    private static String like(String search) {
        return search == null || search.isBlank() ? null : "%" + search.strip().toLowerCase(Locale.ROOT) + "%";
    }

    private static BadRequestException invalid(String message) {
        return new BadRequestException(ErrorCodes.VALIDATION_FAILED, message);
    }
}
