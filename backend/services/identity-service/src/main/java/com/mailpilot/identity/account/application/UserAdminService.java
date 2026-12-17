package com.mailpilot.identity.account.application;

import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.identity.account.application.AccessViews.Caller;
import com.mailpilot.identity.account.application.AccessViews.Invited;
import com.mailpilot.identity.account.application.AccessViews.RoleRef;
import com.mailpilot.identity.account.application.AccessViews.UserDetail;
import com.mailpilot.identity.account.application.AccessViews.UserSummary;
import com.mailpilot.identity.account.domain.EffectiveAccess;
import com.mailpilot.identity.account.domain.Role;
import com.mailpilot.identity.account.domain.RoleRepository;
import com.mailpilot.identity.account.domain.RoleTemplates;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admins manage the users of the organization: invite (the only way in), resend or cancel an
 * invitation, rename, deactivate and reactivate, lift a lockout.
 *
 * <p>Rules that keep the organization manageable: nobody deactivates themselves, the last active
 * Super Admin cannot be deactivated, and only a Super Admin can give the Super Admin role or act on
 * a Super Admin's account.
 */
@Service
public class UserAdminService {

    private static final Logger log = LoggerFactory.getLogger(UserAdminService.class);

    public static final String USER_NOT_FOUND = "USER_NOT_FOUND";
    public static final String ROLE_NOT_FOUND = "ROLE_NOT_FOUND";
    public static final String EMAIL_TAKEN = "EMAIL_TAKEN";
    public static final String CANNOT_CHANGE_OWN_ACCESS = "CANNOT_CHANGE_OWN_ACCESS";
    public static final String SUPER_ADMIN_ONLY = "SUPER_ADMIN_ONLY";
    public static final String LAST_SUPER_ADMIN = "LAST_SUPER_ADMIN";
    public static final String INVALID_STATUS_TRANSITION = "INVALID_STATUS_TRANSITION";
    public static final String CREATED_EVENT = "identity.user.created.v1";
    public static final String INVITATION_CANCELLED_EVENT = "identity.user.invitation-cancelled.v1";
    public static final String DEACTIVATED_EVENT = "identity.user.deactivated.v1";
    public static final String REACTIVATED_EVENT = "identity.user.reactivated.v1";

    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final InvitationService invitations;
    private final SignInSessions sessions;
    private final EventPublisher events;
    private final Clock clock;
    private final AccessPolicy policy;

    public UserAdminService(
            UserAccountRepository users,
            RoleRepository roles,
            InvitationService invitations,
            SignInSessions sessions,
            EventPublisher events,
            Clock clock,
            AccessPolicy policy) {
        this.policy = policy;
        this.users = users;
        this.roles = roles;
        this.invitations = invitations;
        this.sessions = sessions;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<UserSummary> list(PageQuery query) {
        Sort sort = query.toPageable().getSort().and(Sort.by("id")); // stable order across pages
        Instant now = now();
        return users.findAll(AccessSpecifications.users(query), PageRequest.of(query.page(), query.size(), sort))
                .map(u -> new UserSummary(
                        u.getId(),
                        u.getEmail(),
                        u.getName(),
                        u.getStatus().name(),
                        u.isLocked(now),
                        roleRefs(u),
                        u.getLastLoginAt(),
                        u.getCreatedAt()));
    }

    @Transactional(readOnly = true)
    public UserDetail get(UUID id) {
        return detail(load(id));
    }

    /** Creates an INVITED user with roles and emails them a 72-hour link to set their password. */
    @Transactional
    public Invited invite(Caller caller, String email, String name, Collection<UUID> roleIds) {
        String normalized = UserAccount.normalizeEmail(email);
        List<Role> granted = requireRoles(caller, roleIds);
        if (users.existsByEmail(normalized)) {
            throw new ConflictException(EMAIL_TAKEN, "This email address already has a MailPilot account");
        }
        UserAccount user;
        try {
            user = users.saveAndFlush(UserAccount.invite(normalized, name.trim(), granted));
        } catch (DataIntegrityViolationException e) {
            // Lost a race with a concurrent invitation of the same address (ux_user_account_email)
            throw new ConflictException(EMAIL_TAKEN, "This email address already has a MailPilot account");
        }
        events.publish(
                CREATED_EVENT,
                "user/" + user.getId(),
                Map.of("userId", user.getId(), "roles", List.copyOf(user.roleCodes())));
        InvitationService.Link link = invitations.issue(user, true);
        log.info("User {} invited by {}", user.getId(), caller.userId());
        return invited(user, link);
    }

    /**
     * A new link for someone who has not accepted yet; older links stop working. {@code email}: email
     * it to them; otherwise only the admin gets it, to copy and share (Copy invitation link).
     */
    @Transactional
    public Invited newInvitationLink(Caller caller, UUID id, boolean email) {
        UserAccount user = load(id);
        requireMayManage(caller, user);
        InvitationService.Link link = invitations.issue(user, email);
        if (!email) {
            log.info("Invitation link of user {} copied by {}", id, caller.userId());
        }
        return invited(user, link);
    }

    private Invited invited(UserAccount user, InvitationService.Link link) {
        return new Invited(detail(user), link.url().toString(), link.expiresAt());
    }

    /** Withdraws an invitation that was not accepted: the account goes away and the address is free again. */
    @Transactional
    public void cancelInvitation(Caller caller, UUID id) {
        UserAccount user = load(id);
        requireMayManage(caller, user);
        if (user.getStatus() != UserStatus.INVITED) {
            throw new ConflictException(
                    InvitationService.USER_NOT_INVITED,
                    "This user has already accepted the invitation; deactivate them instead");
        }
        Instant now = now();
        invitations.revokeOpen(id, now);
        user.markDeleted(now);
        users.flush();
        events.publish(INVITATION_CANCELLED_EVENT, "user/" + id, Map.of("userId", id));
        log.info("Invitation of user {} cancelled by {}", id, caller.userId());
    }

    @Transactional
    public UserDetail rename(Caller caller, UUID id, long expectedVersion, String name) {
        UserAccount user = loadForUpdate(id, expectedVersion);
        requireMayManage(caller, user);
        user.rename(name.trim());
        users.flush();
        return detail(user);
    }

    /** The user can no longer sign in or get new tokens; their sessions end now. */
    @Transactional
    public UserDetail deactivate(Caller caller, UUID id) {
        if (caller.userId().equals(id)) {
            throw new BusinessRuleException(
                    CANNOT_CHANGE_OWN_ACCESS, "You cannot deactivate yourself; ask another administrator");
        }
        UserAccount user = load(id);
        requireMayManage(caller, user);
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ConflictException(INVALID_STATUS_TRANSITION, "The user is already deactivated");
        }
        if (user.getStatus() == UserStatus.ACTIVE
                && user.hasRole(RoleTemplates.SUPER_ADMIN)
                && users.countWithRole(RoleTemplates.SUPER_ADMIN, Set.of(UserStatus.ACTIVE)) <= 1) {
            throw new BusinessRuleException(
                    LAST_SUPER_ADMIN, "This is the only active Super Admin; make someone else Super Admin first");
        }
        user.deactivate();
        users.flush();
        events.publish(DEACTIVATED_EVENT, "user/" + id, Map.of("userId", id));
        OneTimeTokens.afterCommit(log, "Ending the sessions of a deactivated user", () -> sessions.endAll(id, null));
        log.info("User {} deactivated by {}", id, caller.userId());
        return detail(user);
    }

    @Transactional
    public UserDetail reactivate(Caller caller, UUID id) {
        UserAccount user = load(id);
        requireMayManage(caller, user);
        if (user.getStatus() != UserStatus.DISABLED) {
            throw new ConflictException(INVALID_STATUS_TRANSITION, "Only deactivated users can be reactivated");
        }
        user.reactivate();
        users.flush();
        events.publish(
                REACTIVATED_EVENT,
                "user/" + id,
                Map.of("userId", id, "status", user.getStatus().name()));
        log.info("User {} reactivated by {}", id, caller.userId());
        return detail(user);
    }

    /** Lifts a lockout caused by repeated wrong passwords. */
    @Transactional
    public UserDetail unlock(Caller caller, UUID id) {
        UserAccount user = load(id);
        requireMayManage(caller, user);
        user.unlock();
        users.flush();
        log.info("User {} unlocked by {}", id, caller.userId());
        return detail(user);
    }

    private List<Role> requireRoles(Caller caller, Collection<UUID> roleIds) {
        Set<UUID> wanted = new LinkedHashSet<>(roleIds);
        List<Role> found = roles.findAllById(wanted);
        if (found.size() != wanted.size()) {
            throw new BusinessRuleException(ROLE_NOT_FOUND, "One of the chosen roles does not exist");
        }
        if (!caller.isSuperAdmin() && found.stream().anyMatch(r -> r.getCode().equals(RoleTemplates.SUPER_ADMIN))) {
            throw new BusinessRuleException(SUPER_ADMIN_ONLY, "Only a Super Admin can give the Super Admin role");
        }
        policy.checkRolesToGive(policy.giver(caller), found);
        return found;
    }

    /** Super Admin accounts are managed by Super Admins only. */
    static void requireMayManage(Caller caller, UserAccount user) {
        if (!caller.isSuperAdmin() && user.hasRole(RoleTemplates.SUPER_ADMIN)) {
            throw new BusinessRuleException(SUPER_ADMIN_ONLY, "Only a Super Admin can change a Super Admin's account");
        }
    }

    private UserAccount load(UUID id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException(USER_NOT_FOUND, "User not found"));
    }

    private UserAccount loadForUpdate(UUID id, long expectedVersion) {
        UserAccount user = load(id);
        if (user.getVersion() != expectedVersion) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "The user was changed by someone else; reload and try again");
        }
        return user;
    }

    private static List<RoleRef> roleRefs(UserAccount u) {
        return u.getRoles().stream()
                .map(r -> new RoleRef(r.getId(), r.getCode(), r.getName()))
                .sorted(Comparator.comparing(RoleRef::name))
                .toList();
    }

    private UserDetail detail(UserAccount u) {
        Instant now = now();
        EffectiveAccess access = policy.of(u);
        return new UserDetail(
                u.getId(),
                u.getEmail(),
                u.getName(),
                u.getStatus().name(),
                u.isLocked(now),
                u.isLocked(now) ? u.getLockedUntil() : null,
                u.isMustChangePassword(),
                roleRefs(u),
                List.copyOf(access.permissions()),
                List.copyOf(access.permissionScopes()),
                u.getLastLoginAt(),
                u.getPasswordChangedAt(),
                u.getCreatedAt(),
                u.getUpdatedAt(),
                u.getVersion());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
