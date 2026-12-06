package com.mailpilot.identity.account.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.access.application.AccessAdministration;
import com.mailpilot.identity.access.application.AccessAdministration.AssignmentInput;
import com.mailpilot.identity.access.application.AccessAdministration.AssignmentView;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.mfa.application.MfaService;
import com.mailpilot.identity.session.application.SessionRegistry;
import com.mailpilot.identity.tenancy.application.TenantEntitlements;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** People of the caller's company (module 4.1): list, invite, rename, deactivate. */
@Service
public class UserAdministration {

    private final UserAccountRepository accounts;
    private final AccessAdministration access;
    private final InvitationService invitations;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;
    private final Clock clock;
    private final MfaService mfa;
    private final TenantEntitlements entitlements;
    private final SessionRegistry sessions;

    public UserAdministration(
            UserAccountRepository accounts,
            AccessAdministration access,
            InvitationService invitations,
            OutboxEventPublisher events,
            AuditRecorder audit,
            Clock clock,
            MfaService mfa,
            TenantEntitlements entitlements,
            SessionRegistry sessions) {
        this.sessions = sessions;
        this.mfa = mfa;
        this.entitlements = entitlements;
        this.accounts = accounts;
        this.access = access;
        this.invitations = invitations;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    public record UserView(
            UUID id,
            String name,
            String email,
            String status,
            Instant lastLoginAt,
            Instant invitedAt,
            List<AssignmentView> roles,
            boolean mfaEnabled,
            Long version) {}

    public record InviteInput(String email, String name, List<AssignmentInput> roles) {}

    @Transactional(readOnly = true)
    public Page<UserView> list(String search, String status, Pageable page) {
        UUID tenantId = TenantContext.requireTenantId();
        UserStatus filter = status == null || status.isBlank() ? null : UserStatus.valueOf(status);
        String like =
                search == null || search.isBlank() ? null : "%" + search.strip().toLowerCase(Locale.ROOT) + "%";
        Page<UserAccount> found = accounts.findInTenant(tenantId, filter, like, page);
        Set<UUID> withMfa = mfa.enabledAmong(found.map(UserAccount::getId).getContent());
        return found.map(u -> view(u, withMfa.contains(u.getId())));
    }

    @Transactional(readOnly = true)
    public UserView get(UUID id) {
        return view(find(id));
    }

    @Transactional
    public UserView rename(UUID id, String name) {
        UserAccount user = find(id);
        String before = user.getName();
        user.rename(name);
        accounts.flush();
        audit.record(
                "identity.user.updated",
                "UserAccount",
                id,
                Map.of("name", Map.of("from", before, "to", user.getName())));
        return view(user);
    }

    @Transactional
    public UserView deactivate(UUID id) {
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        if (me.userId().equals(id)) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "You cannot deactivate yourself.");
        }
        UserAccount user = find(id);
        if (user.getStatus() == UserStatus.DISABLED) {
            return view(user);
        }
        UUID tenantId = TenantContext.requireTenantId();
        if (access.isOwnerOf(tenantId, id)) {
            if (!me.roles().contains(com.mailpilot.identity.access.application.SystemRoles.TENANT_OWNER)) {
                throw new com.mailpilot.common.web.error.Exceptions.PermissionDeniedException(
                        ErrorCodes.PERMISSION_DENIED, "Only an Owner can deactivate an Owner.");
            }
            access.requireAnotherOwner(tenantId, id);
        }
        if (user.getStatus() == UserStatus.INVITED) {
            invitations.revokeOpen(id);
        }
        user.setStatus(UserStatus.DISABLED);
        accounts.flush();
        sessions.endAll(id, SessionRegistry.DEACTIVATED);
        statusChanged(user, "identity.user.deactivated");
        return view(user);
    }

    @Transactional
    public UserView activate(UUID id) {
        UserAccount user = find(id);
        if (user.getStatus() != UserStatus.DISABLED) {
            return view(user);
        }
        entitlements.requireRoomForUsers(TenantContext.requireTenantId(), 1);
        // Someone who never accepted their invitation goes back to INVITED and needs a new invitation.
        user.setStatus(user.getPasswordHash() == null ? UserStatus.INVITED : UserStatus.ACTIVE);
        accounts.flush();
        statusChanged(user, "identity.user.activated");
        return view(user);
    }

    @Transactional
    public UserView invite(InviteInput input) {
        UUID tenantId = TenantContext.requireTenantId();
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        String email = input.email().strip();
        if (accounts.findActiveByEmail(UserAccount.normalize(email)).isPresent()) {
            throw new ConflictException(
                    ErrorCodes.DUPLICATE, "This email can't be invited. It may already belong to a MailPilot account.");
        }
        entitlements.requireRoomForUsers(tenantId, 1);
        UserAccount user = UserAccount.tenantUser(tenantId, email, input.name().strip(), UserStatus.INVITED);
        try {
            accounts.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(
                    ErrorCodes.DUPLICATE, "This email can't be invited. It may already belong to a MailPilot account.");
        }
        access.replaceAssignments(user.getId(), input.roles());
        invitations.issue(user, me.userId(), me.name());
        audit.record("identity.user.invited", "UserAccount", user.getId(), Map.of("email", user.getEmail()));
        entitlements.reportUsers(tenantId);
        return view(user);
    }

    @Transactional
    public UserView resendInvitation(UUID id) {
        UserAccount user = find(id);
        if (user.getStatus() != UserStatus.INVITED) {
            throw new BusinessRuleException(ErrorCodes.INVALID_STATE_TRANSITION, "This person has already joined.");
        }
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        invitations.issue(user, me.userId(), me.name());
        audit.record("identity.user.invitation_resent", "UserAccount", id, Map.of());
        return view(user);
    }

    /** Cancels a pending invitation: the person is removed and the email can be invited again. */
    @Transactional
    public void revokeInvitation(UUID id) {
        UserAccount user = find(id);
        if (user.getStatus() != UserStatus.INVITED
                && !(user.getStatus() == UserStatus.DISABLED && user.getPasswordHash() == null)) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION, "This person has already joined. Deactivate them instead.");
        }
        invitations.revokeOpen(id);
        user.markDeleted(clock.instant());
        accounts.flush();
        audit.record("identity.user.invitation_revoked", "UserAccount", id, Map.of("email", user.getEmail()));
        entitlements.reportUsers(user.getTenantId());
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
        entitlements.reportUsers(user.getTenantId());
    }

    /**
     * Turns off two-step sign-in for someone who lost their phone; they set it up again at next sign-in
     * when it is required. Not for yourself (use your own settings, which need a current code), and only
     * an Owner may reset an Owner.
     */
    @Transactional
    public UserView resetMfa(UUID id) {
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        if (me.userId().equals(id)) {
            throw new BusinessRuleException(
                    ErrorCodes.INVALID_STATE_TRANSITION, "Turn off two-step sign-in in your own account settings.");
        }
        UserAccount user = find(id);
        if (access.isOwnerOf(TenantContext.requireTenantId(), id)
                && !me.roles().contains(com.mailpilot.identity.access.application.SystemRoles.TENANT_OWNER)) {
            throw new com.mailpilot.common.web.error.Exceptions.PermissionDeniedException(
                    ErrorCodes.PERMISSION_DENIED, "Only an Owner can reset two-step sign-in for an Owner.");
        }
        mfa.reset(id);
        return view(user, false);
    }

    private UserAccount find(UUID id) {
        return accounts.findInTenant(TenantContext.requireTenantId(), id)
                .orElseThrow(() -> new NotFoundException("Person not found."));
    }

    private UserView view(UserAccount u) {
        return view(u, mfa.isEnabled(u.getId()));
    }

    private UserView view(UserAccount u, boolean mfaEnabled) {
        Instant invitedAt = u.getStatus() == UserStatus.INVITED
                ? invitations.lastSent(u.getId()).orElse(null)
                : null;
        return new UserView(
                u.getId(),
                u.getName(),
                u.getEmail(),
                u.getStatus().name(),
                u.getLastLoginAt(),
                invitedAt,
                access.assignmentsOf(u.getId()),
                mfaEnabled,
                u.getVersion());
    }
}
