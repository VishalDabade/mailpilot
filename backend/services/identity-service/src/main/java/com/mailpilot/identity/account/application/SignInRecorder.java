package com.mailpilot.identity.account.application;

import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.config.IdentityProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Password sign-in bookkeeping: lockout after repeated wrong passwords, and the last sign-in time. */
@Component
public class SignInRecorder {

    private static final Logger log = LoggerFactory.getLogger(SignInRecorder.class);

    private final UserAccountRepository accounts;
    private final Clock clock;
    private final IdentityProperties.Lockout lockout;

    public SignInRecorder(UserAccountRepository accounts, Clock clock, IdentityProperties properties) {
        this.accounts = accounts;
        this.clock = clock;
        this.lockout = properties.lockout();
    }

    @EventListener
    @Transactional
    public void onSuccess(AuthenticationSuccessEvent event) {
        if (event.getAuthentication() instanceof UsernamePasswordAuthenticationToken auth) {
            accounts.findById(UUID.fromString(auth.getName()))
                    .ifPresent(account -> account.recordSuccessfulLogin(clock.instant()));
        }
    }

    @EventListener
    @Transactional
    public void onWrongPassword(AuthenticationFailureBadCredentialsEvent event) {
        if (!(event.getAuthentication() instanceof UsernamePasswordAuthenticationToken attempt)) {
            return;
        }
        String email = String.valueOf(attempt.getPrincipal());
        Instant now = clock.instant();
        accounts.findByEmailNormalized(UserAccount.normalize(email)).ifPresent(account -> {
            if (account.recordFailedAttempt(now, lockout.maxAttempts(), lockout.duration())) {
                log.warn("Account {} locked after {} wrong passwords", account.getId(), lockout.maxAttempts());
            }
        });
    }
}
