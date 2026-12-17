package com.mailpilot.identity.account.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.PasswordReset;
import com.mailpilot.identity.account.domain.PasswordResetRepository;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Forgot password: an ACTIVE user asks for a link and chooses a new password with it.
 *
 * <ul>
 *   <li>Asking never reveals whether an account exists: the answer is always the same, and links go
 *       only to active accounts.</li>
 *   <li>The token is 256 random bits; only its SHA-256 is stored. A link works once, for 1 hour; a new
 *       link replaces older ones; at most one link per minute.</li>
 *   <li>The new password follows the password policy, ends a lockout and ends every session.</li>
 * </ul>
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    public static final String REQUESTED_EVENT = "identity.user.password-reset-requested.v1";

    private final UserAccountRepository users;
    private final PasswordResetRepository resets;
    private final AccountMail mail;
    private final SignInSessions sessions;
    private final PasswordEncoder passwords;
    private final EventPublisher events;
    private final PasswordResetProperties props;
    private final Clock clock;

    public PasswordResetService(
            UserAccountRepository users,
            PasswordResetRepository resets,
            AccountMail mail,
            SignInSessions sessions,
            PasswordEncoder passwords,
            EventPublisher events,
            PasswordResetProperties props,
            Clock clock) {
        this.users = users;
        this.resets = resets;
        this.mail = mail;
        this.sessions = sessions;
        this.passwords = passwords;
        this.events = events;
        this.props = props;
        this.clock = clock;
    }

    /** Any unusable link: unknown, expired, replaced, already used, or the account is not active. */
    public static class InvalidResetLinkException extends RuntimeException {
        InvalidResetLinkException() {
            super("Password reset link is not valid");
        }
    }

    /** What the choose-a-password page may show about a valid link. */
    public record ResetPreview(String email, String name, Instant expiresAt) {}

    /** Sends a link if the email belongs to an active account; says nothing either way. */
    @Transactional
    public void request(String email) {
        Optional<UserAccount> found = users.findByEmail(UserAccount.normalizeEmail(email));
        if (found.isEmpty() || found.get().getStatus() != UserStatus.ACTIVE) {
            log.debug("Password reset asked for an address without an active account");
            return;
        }
        UserAccount user = found.get();
        Instant now = now();
        if (resets.existsByUserIdAndCreatedAtAfter(user.getId(), now.minus(props.minInterval()))) {
            log.info(
                    "Password reset for user {} ignored: a link was sent less than {} ago",
                    user.getId(),
                    props.minInterval());
            return;
        }
        resets.findAllByUserIdAndUsedAtIsNullAndRevokedAtIsNull(user.getId()).forEach(r -> r.revoke(now));
        String token = OneTimeTokens.newToken();
        PasswordReset reset =
                resets.save(new PasswordReset(user.getId(), OneTimeTokens.sha256(token), now.plus(props.ttl())));
        events.publish(
                REQUESTED_EVENT,
                "user/" + user.getId(),
                Map.of("userId", user.getId(), "expiresAt", reset.getExpiresAt().toString()));
        URI link = UriComponentsBuilder.fromUri(props.resetUrl())
                .queryParam("token", token)
                .build()
                .toUri();
        String to = user.getEmail();
        String name = user.getName();
        Instant expiresAt = reset.getExpiresAt();
        OneTimeTokens.afterCommit(log, "The password reset email", () -> mail.passwordReset(to, name, link, expiresAt));
        log.info("Password reset link for user {} created, valid until {}", user.getId(), expiresAt);
    }

    @Transactional(readOnly = true)
    public ResetPreview preview(String token) {
        Usable u = usable(token);
        return new ResetPreview(
                u.user().getEmail(), u.user().getName(), u.reset().getExpiresAt());
    }

    /** Sets the new password; this and every other open link stop working, and every session ends. */
    @Transactional
    public void reset(String token, String password) {
        Usable u = usable(token);
        UserAccount user = u.user();
        AccountService.requireAcceptable(PasswordPolicy.violations(password, user.getEmail(), user.getName()));
        Instant now = now();
        // Nobody is signed in: the audit trail records the person who used their own link.
        try (ActorContext.Scope ignored = ActorContext.bind(user.getId(), user.getName())) {
            u.reset().use(now);
            resets.findAllByUserIdAndUsedAtIsNullAndRevokedAtIsNull(user.getId())
                    .forEach(r -> r.revoke(now));
            user.changePassword(passwords.encode(password), now);
            users.flush();
        }
        UUID userId = user.getId();
        events.publish(
                AccountService.PASSWORD_CHANGED_EVENT, "user/" + userId, Map.of("userId", userId, "how", "RESET"));
        String email = user.getEmail();
        String name = user.getName();
        OneTimeTokens.afterCommit(log, "Ending the sessions", () -> sessions.endAll(userId, null));
        OneTimeTokens.afterCommit(log, "The password-changed email", () -> mail.passwordChanged(email, name, now));
        log.info("User {} chose a new password with a reset link", userId);
    }

    private record Usable(PasswordReset reset, UserAccount user) {}

    private Usable usable(String token) {
        if (!OneTimeTokens.plausible(token)) {
            throw new InvalidResetLinkException();
        }
        Instant now = now();
        return resets.findByTokenHash(OneTimeTokens.sha256(token))
                .filter(r -> r.isUsable(now))
                .flatMap(r -> users.findById(r.getUserId())
                        .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                        .map(user -> new Usable(r, user)))
                .orElseThrow(InvalidResetLinkException::new);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
