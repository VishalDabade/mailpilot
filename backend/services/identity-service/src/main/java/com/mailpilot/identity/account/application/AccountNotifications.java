package com.mailpilot.identity.account.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * What identity-service tells people through the notification centre in platform-service (F-06). The
 * kinds and their texts live in platform-service's catalog; this only says who, which kind and the
 * values. Sent in the caller's transaction, so nothing is announced that did not happen.
 */
@Component
public class AccountNotifications {

    static final String PASSWORD_CHANGED = "security.password_changed";
    static final String ACCOUNT_LOCKED = "security.account_locked";
    static final String ACCESS_CHANGED = "security.access_changed";
    static final String INVITATION_ACCEPTED = "team.invitation_accepted";
    static final String INVITATION_EXPIRED = "team.invitation_expired";

    private final Notifier notifier;
    private final UserAccountRepository users;

    AccountNotifications(Notifier notifier, UserAccountRepository users) {
        this.notifier = notifier;
        this.users = users;
    }

    /**
     * Called for the {@code identity.user.password-changed.v1} event, after the change committed.
     * {@code how}: CHANGED (by them, signed in) or RESET (with an emailed link).
     */
    @org.springframework.transaction.annotation.Transactional
    public void passwordChanged(UUID userId, String how) {
        users.findById(userId)
                .ifPresent(user -> notifier.notify(PASSWORD_CHANGED, to(user), Map.of("how", how), "/profile"));
    }

    void accountLocked(UserAccount user, Instant until) {
        notifier.notify(ACCOUNT_LOCKED, to(user), Map.of("until", until.toString()), null);
    }

    /** {@code what}: "roles" or "exceptions"; by whoever is acting now. */
    void accessChanged(UserAccount user, String what) {
        notifier.notify(
                ACCESS_CHANGED,
                to(user),
                Map.of("what", what, "by", ActorContext.currentName().orElse("An administrator")),
                "/profile");
    }

    /** Tells whoever sent the invitation; nobody when the system sent it or they are gone. */
    void invitationAccepted(UUID invitedBy, UserAccount joined) {
        inviter(invitedBy)
                .ifPresent(inviter -> notifier.notify(
                        INVITATION_ACCEPTED,
                        to(inviter),
                        Map.of("name", joined.getName(), "email", joined.getEmail()),
                        "/team/users/" + joined.getId()));
    }

    void invitationExpired(UUID invitedBy, UserAccount invitee, Instant expiredAt) {
        inviter(invitedBy)
                .ifPresent(inviter -> notifier.notify(
                        INVITATION_EXPIRED,
                        to(inviter),
                        Map.of(
                                "name", invitee.getName(),
                                "email", invitee.getEmail(),
                                "expiredAt", expiredAt.toString()),
                        "/team/users/" + invitee.getId()));
    }

    private java.util.Optional<UserAccount> inviter(UUID id) {
        if (id == null || ActorContext.SYSTEM.equals(id)) {
            return java.util.Optional.empty();
        }
        return users.findById(id).filter(u -> u.getStatus() == UserStatus.ACTIVE);
    }

    private static Recipient to(UserAccount user) {
        return new Recipient(user.getId(), user.getEmail(), user.getName());
    }
}
