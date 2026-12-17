package com.mailpilot.identity.account.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserInvitation;
import com.mailpilot.identity.account.domain.UserInvitationRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Invitation links let an INVITED user set their first password (invite only: nobody registers
 * themselves).
 *
 * <ul>
 *   <li>The token is 256 random bits; only its SHA-256 is stored. A link works once, for 72 hours.</li>
 *   <li>A new invitation replaces the user's earlier unused ones.</li>
 *   <li>Every unusable link reads the same ("expired or already used"), so the page reveals nothing
 *       about which tokens or accounts exist.</li>
 * </ul>
 */
@Service
public class InvitationService {

    private static final Logger log = LoggerFactory.getLogger(InvitationService.class);

    public static final String USER_NOT_INVITED = "USER_NOT_INVITED";
    public static final String INVITED_EVENT = "identity.user.invited.v1";
    public static final String ACTIVATED_EVENT = "identity.user.activated.v1";

    private final UserAccountRepository users;
    private final UserInvitationRepository invitations;
    private final AccountMail mail;
    private final PasswordEncoder passwords;
    private final EventPublisher events;
    private final AccountNotifications notifications;
    private final InvitationProperties props;
    private final Clock clock;

    public InvitationService(
            UserAccountRepository users,
            UserInvitationRepository invitations,
            AccountMail mail,
            PasswordEncoder passwords,
            EventPublisher events,
            InvitationProperties props,
            Clock clock,
            AccountNotifications notifications) {
        this.notifications = notifications;
        this.users = users;
        this.invitations = invitations;
        this.mail = mail;
        this.passwords = passwords;
        this.events = events;
        this.props = props;
        this.clock = clock;
    }

    /** What the set-password page may show about a valid invitation. */
    public record InvitationPreview(String email, String name, Instant expiresAt) {}

    /** Any unusable link: unknown, expired, replaced, already used, or the user is no longer invited. */
    public static class InvalidInvitationException extends RuntimeException {
        InvalidInvitationException() {
            super("Invitation link is not valid");
        }
    }

    /** A new invitation link (a credential: the caller shows it only to the admin who asked). */
    public record Link(URI url, Instant expiresAt) {}

    /**
     * A new link for an INVITED user; earlier links stop working. {@code email}: also email it to them
     * (after commit); otherwise the admin copies it and shares it themselves. Joins the caller's
     * transaction.
     */
    @Transactional
    public Link issue(UserAccount user, boolean email) {
        if (user.getStatus() != UserStatus.INVITED) {
            throw new ConflictException(USER_NOT_INVITED, "This user has already accepted an invitation");
        }
        Instant now = now();
        revokeOpen(user.getId(), now);
        String token = OneTimeTokens.newToken();
        UserInvitation invitation =
                invitations.save(new UserInvitation(user.getId(), OneTimeTokens.sha256(token), now.plus(props.ttl())));
        events.publish(
                INVITED_EVENT,
                "user/" + user.getId(),
                Map.of(
                        "userId",
                        user.getId(),
                        "expiresAt",
                        invitation.getExpiresAt().toString()));
        URI link = UriComponentsBuilder.fromUri(props.acceptUrl())
                .queryParam("token", token)
                .build()
                .toUri();
        String address = user.getEmail();
        String name = user.getName();
        Instant expiresAt = invitation.getExpiresAt();
        if (email) {
            OneTimeTokens.afterCommit(
                    log, "The invitation email", () -> mail.invitation(address, name, link, expiresAt));
        }
        log.info(
                "Invitation for user {} created ({}), valid until {}",
                user.getId(),
                email ? "emailed" : "link for the admin to share",
                expiresAt);
        return new Link(link, expiresAt);
    }

    /** Unused links of the user stop working (invitation cancelled, or replaced). */
    @Transactional
    public void revokeOpen(UUID userId, Instant now) {
        invitations.findAllByUserIdAndAcceptedAtIsNullAndRevokedAtIsNull(userId).forEach(i -> i.revoke(now));
    }

    /** For the set-password page: whose invitation it is, or a failure if the link cannot be used. */
    @Transactional(readOnly = true)
    public InvitationPreview preview(String token) {
        Usable u = usable(token);
        return new InvitationPreview(
                u.user().getEmail(), u.user().getName(), u.invitation().getExpiresAt());
    }

    /**
     * Sets the first password and activates the account; the link stops working. Returns the email
     * (the login name) so the page can sign the person in.
     */
    @Transactional
    public String accept(String token, String password) {
        Usable u = usable(token);
        UserAccount user = u.user();
        AccountService.requireAcceptable(PasswordPolicy.violations(password, user.getEmail(), user.getName()));
        Instant now = now();
        // Nobody is signed in yet: the audit trail records the invitee. Audit events are taken at flush.
        try (ActorContext.Scope ignored = ActorContext.bind(user.getId(), user.getName())) {
            u.invitation().accept(now);
            user.activateWithPassword(passwords.encode(password), now);
            users.flush();
        }
        events.publish(ACTIVATED_EVENT, "user/" + user.getId(), Map.of("userId", user.getId()));
        notifications.invitationAccepted(u.invitation().getCreatedBy(), user);
        log.info("User {} accepted their invitation", user.getId());
        return user.getEmail();
    }

    /**
     * Tells inviters about invitations that ran out unused (F-06), each once. Invitations of people who
     * meanwhile have an account, or were replaced by a newer link, are only marked.
     *
     * @return inviters told
     */
    @Transactional
    public int noticeExpired() {
        Instant now = now();
        int told = 0;
        for (UserInvitation invitation : invitations
                .findTop100ByExpiresAtBeforeAndAcceptedAtIsNullAndRevokedAtIsNullAndExpiryNotifiedAtIsNullOrderByExpiresAt(
                        now)) {
            invitation.expiryNotified(now);
            UserAccount invitee = users.findById(invitation.getUserId()).orElse(null);
            if (invitee != null && invitee.getStatus() == UserStatus.INVITED) {
                notifications.invitationExpired(invitation.getCreatedBy(), invitee, invitation.getExpiresAt());
                told++;
            }
        }
        return told;
    }

    private record Usable(UserInvitation invitation, UserAccount user) {}

    private Usable usable(String token) {
        if (!OneTimeTokens.plausible(token)) {
            throw new InvalidInvitationException();
        }
        Instant now = now();
        return invitations
                .findByTokenHash(OneTimeTokens.sha256(token))
                .filter(i -> i.isUsable(now))
                .flatMap(i -> users.findById(i.getUserId())
                        .filter(user -> user.getStatus() == UserStatus.INVITED)
                        .map(user -> new Usable(i, user)))
                .orElseThrow(InvalidInvitationException::new);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
