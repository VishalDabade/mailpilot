package com.mailpilot.identity.account.application;

import com.mailpilot.common.crypto.Hashing;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.account.domain.SignInOutcome;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.config.IdentityProperties;
import com.mailpilot.identity.mfa.application.MfaService;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationFailureDisabledEvent;
import org.springframework.security.authentication.event.AuthenticationFailureLockedEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Password sign-in bookkeeping: lockout after repeated failures (reference rule), last login time and
 * sign-in history (module 3.2). Listens to Spring Security's authentication events; bearer-token
 * authentications of API calls are ignored.
 */
@Component
public class SignInRecorder {

    private static final Logger log = LoggerFactory.getLogger(SignInRecorder.class);

    private final UserAccountRepository accounts;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final IdentityProperties.Lockout lockout;
    private final MfaService mfa;

    public SignInRecorder(
            UserAccountRepository accounts,
            JdbcClient jdbc,
            Clock clock,
            IdentityProperties properties,
            MfaService mfa) {
        this.accounts = accounts;
        this.mfa = mfa;
        this.jdbc = jdbc;
        this.clock = clock;
        this.lockout = properties.lockout();
    }

    @EventListener
    @Transactional
    public void onSuccess(AuthenticationSuccessEvent event) {
        if (!(event.getAuthentication() instanceof UsernamePasswordAuthenticationToken auth)) {
            return;
        }
        Instant now = clock.instant();
        accounts.findById(UUID.fromString(auth.getName())).ifPresent(account -> {
            if (mfa.available() && mfa.isEnabled(account.getId())) {
                // Not signed in until the code: keep the failure count, or a known password would allow
                // unlimited code guesses (password, 4 guesses, password, ...).
                record(account, account.getEmail(), SignInOutcome.PASSWORD_ACCEPTED, now);
                return;
            }
            account.recordSuccessfulLogin(now);
            record(account, account.getEmail(), SignInOutcome.SUCCESS, now);
        });
    }

    @EventListener
    @Transactional
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        if (!(event.getAuthentication() instanceof UsernamePasswordAuthenticationToken attempt)) {
            return;
        }
        String email = String.valueOf(attempt.getPrincipal());
        Instant now = clock.instant();
        Optional<UserAccount> found = accounts.findActiveByEmail(UserAccount.normalize(email));
        if (found.isEmpty()) {
            record(null, email, SignInOutcome.UNKNOWN_USER, now);
            return;
        }
        UserAccount account = found.get();
        SignInOutcome outcome;
        if (event instanceof AuthenticationFailureLockedEvent) {
            outcome = SignInOutcome.LOCKED;
        } else if (event instanceof AuthenticationFailureDisabledEvent) {
            outcome = SignInOutcome.DISABLED;
        } else if (event instanceof AuthenticationFailureBadCredentialsEvent) {
            boolean lockedNow = account.recordFailedAttempt(now, lockout.maxAttempts(), lockout.duration());
            outcome = lockedNow ? SignInOutcome.LOCKED_NOW : SignInOutcome.BAD_CREDENTIALS;
            if (lockedNow) {
                log.warn("Account {} locked after {} failed sign-ins", account.getId(), lockout.maxAttempts());
            }
        } else {
            outcome = SignInOutcome.BAD_CREDENTIALS;
        }
        record(account, email, outcome, now);
    }

    /** A correct second-step code: recorded in the sign-in history. */
    @Transactional
    public void mfaPassed(UUID userId) {
        Instant now = clock.instant();
        accounts.findById(userId).ifPresent(account -> {
            account.recordSuccessfulLogin(now);
            record(account, account.getEmail(), SignInOutcome.MFA_SUCCESS, now);
        });
    }

    /** A wrong second-step code counts towards the same lockout as wrong passwords; true when now locked. */
    @Transactional
    public boolean mfaFailed(UUID userId) {
        Instant now = clock.instant();
        return accounts.findById(userId)
                .map(account -> {
                    boolean lockedNow = account.recordFailedAttempt(now, lockout.maxAttempts(), lockout.duration());
                    record(
                            account,
                            account.getEmail(),
                            lockedNow ? SignInOutcome.MFA_LOCKED_NOW : SignInOutcome.MFA_FAILED,
                            now);
                    if (lockedNow) {
                        log.warn(
                                "Account {} locked after {} wrong sign-in codes",
                                account.getId(),
                                lockout.maxAttempts());
                    }
                    return lockedNow;
                })
                .orElse(false);
    }

    private void record(UserAccount account, String email, SignInOutcome outcome, Instant now) {
        String ip = null;
        String agent = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            ip = request.getRemoteAddr();
            agent = request.getHeader("User-Agent");
            agent = agent == null ? null : agent.substring(0, Math.min(agent.length(), 300));
        }
        jdbc.sql(
                        """
                INSERT INTO sign_in_event (id, user_id, tenant_id, email_hash, outcome, ip, user_agent, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        UuidBytes.toBytes(UuidV7.next()),
                        account == null ? null : UuidBytes.toBytes(account.getId()),
                        account == null ? null : UuidBytes.toBytes(account.getTenantId()),
                        Hashing.emailHash(email),
                        outcome.name(),
                        ip,
                        agent,
                        Timestamp.from(now))
                .update();
    }
}
