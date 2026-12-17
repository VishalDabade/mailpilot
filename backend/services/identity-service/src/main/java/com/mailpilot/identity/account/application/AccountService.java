package com.mailpilot.identity.account.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.domain.EffectiveAccess;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Account use cases of sign-in, token issuing, the change-password page and the /me API. */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    public static final String WEAK_PASSWORD = "WEAK_PASSWORD";
    public static final String WRONG_PASSWORD = "WRONG_PASSWORD";
    public static final String PASSWORD_CHANGED_EVENT = "identity.user.password-changed.v1";

    private final UserAccountRepository users;
    private final PasswordEncoder passwords;
    private final SignInSessions sessions;
    private final AccountMail mail;
    private final EventPublisher events;
    private final AccountNotifications notifications;
    private final Clock clock;
    private final AccessPolicy policy;

    public AccountService(
            UserAccountRepository users,
            PasswordEncoder passwords,
            SignInSessions sessions,
            AccountMail mail,
            EventPublisher events,
            Clock clock,
            AccessPolicy policy,
            AccountNotifications notifications) {
        this.policy = policy;
        this.notifications = notifications;
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.mail = mail;
        this.events = events;
        this.clock = clock;
    }

    /** Sign-in lookup by email (case-insensitive). */
    @Transactional(readOnly = true)
    public Optional<LoginAccount> findForLogin(String email) {
        return users.findByEmail(UserAccount.normalizeEmail(email))
                .map(u -> new LoginAccount(u.getId(), u.getPasswordHash(), u.canLogIn(), u.isLocked(now())));
    }

    /** Every wrong password; locks the account after too many. Own transaction: the failed sign-in rolls nothing back. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedLogin(String email, int maxAttempts, Duration lockFor) {
        users.findByEmail(UserAccount.normalizeEmail(email)).ifPresent(u -> {
            boolean wasLocked = u.isLocked(now());
            u.recordFailedLogin(maxAttempts, lockFor, now());
            if (!wasLocked && u.isLocked(now())) {
                log.warn("Account {} locked until {} after repeated wrong passwords", u.getId(), u.getLockedUntil());
                notifications.accountLocked(u, u.getLockedUntil());
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccessfulLogin(UUID userId) {
        users.findById(userId).ifPresent(u -> u.recordSuccessfulLogin(now()));
    }

    /** Whether the person must choose a new password before using MailPilot (first Super Admin). */
    @Transactional(readOnly = true)
    public boolean mustChangePassword(UUID userId) {
        return users.findById(userId).map(UserAccount::isMustChangePassword).orElse(false);
    }

    /** What goes into the tokens; rebuilt at every renewal, so changes apply within 15 minutes. */
    @Transactional(readOnly = true)
    public TokenClaims claimsFor(UUID userId) {
        return users.findById(userId)
                .map(u -> {
                    EffectiveAccess access = policy.of(u);
                    return new TokenClaims(
                            u.canLogIn() && !u.isMustChangePassword(),
                            u.getName(),
                            u.getEmail(),
                            u.roleCodes(),
                            access.permissions(),
                            access.permissionScopes());
                })
                .orElseGet(() -> new TokenClaims(false, null, null, Set.of(), Set.of(), Set.of()));
    }

    /** The signed-in person changes their own display name; the email (sign-in name) stays. */
    @Transactional
    public MeView rename(UUID userId, String name) {
        UserAccount u = users.findById(userId).orElseThrow(() -> NotFoundException.of("UserAccount"));
        u.rename(name.trim());
        users.flush();
        return me(userId);
    }

    @Transactional(readOnly = true)
    public MeView me(UUID userId) {
        UserAccount u = users.findById(userId).orElseThrow(() -> NotFoundException.of("UserAccount"));
        EffectiveAccess access = policy.of(u);
        return new MeView(
                u.getId(),
                u.getEmail(),
                u.getName(),
                u.roleCodes(),
                access.permissions(),
                access.permissionScopes(),
                u.getLastLoginAt(),
                u.getPasswordChangedAt());
    }

    /**
     * The signed-in person chooses a new password. Needs the current one; ends every other session
     * of theirs and tells them by email.
     *
     * @param currentSessionId the session the change is made in; it stays signed in
     */
    @Transactional
    public void changePassword(UUID userId, String currentSessionId, String currentPassword, String newPassword) {
        UserAccount user = users.findById(userId).orElseThrow(() -> NotFoundException.of("UserAccount"));
        if (currentPassword == null
                || user.getPasswordHash() == null
                || !passwords.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessRuleException(
                    WRONG_PASSWORD,
                    "Your current password is not correct.",
                    List.of(new ApiFieldError(
                            "currentPassword", WRONG_PASSWORD, "Your current password is not correct.")));
        }
        List<String> problems = PasswordPolicy.violations(newPassword, user.getEmail(), user.getName());
        if (problems.isEmpty() && passwords.matches(newPassword, user.getPasswordHash())) {
            problems = List.of("Choose a password different from your current one.");
        }
        requireAcceptable(problems);
        Instant now = now();
        try (ActorContext.Scope ignored = ActorContext.bind(user.getId(), user.getName())) {
            user.changePassword(passwords.encode(newPassword), now);
            users.flush();
        }
        events.publish(PASSWORD_CHANGED_EVENT, "user/" + userId, Map.of("userId", userId, "how", "CHANGED"));
        String email = user.getEmail();
        String name = user.getName();
        OneTimeTokens.afterCommit(log, "Ending the other sessions", () -> sessions.endAll(userId, currentSessionId));
        OneTimeTokens.afterCommit(log, "The password-changed email", () -> mail.passwordChanged(email, name, now));
        log.info("User {} changed their password", userId);
    }

    static void requireAcceptable(List<String> problems) {
        if (!problems.isEmpty()) {
            throw new BusinessRuleException(
                    WEAK_PASSWORD,
                    String.join(" ", problems),
                    problems.stream()
                            .map(p -> new ApiFieldError("password", WEAK_PASSWORD, p))
                            .toList());
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** Minimal view for Spring Security's UserDetailsService. */
    public record LoginAccount(UUID id, String passwordHash, boolean enabled, boolean locked) {}

    /**
     * @param mayHaveTokens false once the user is deactivated, or while they must change their
     *     password: an open sign-in session must not keep producing tokens
     */
    public record TokenClaims(
            boolean mayHaveTokens,
            String name,
            String email,
            Set<String> roles,
            Set<String> permissions,
            Set<String> permissionScopes) {}

    public record MeView(
            UUID id,
            String email,
            String name,
            Set<String> roles,
            Set<String> permissions,
            Set<String> permissionScopes,
            Instant lastLoginAt,
            Instant passwordChangedAt) {}
}
