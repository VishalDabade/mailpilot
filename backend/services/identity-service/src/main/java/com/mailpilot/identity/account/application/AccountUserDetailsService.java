package com.mailpilot.identity.account.application;

import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.tenancy.application.TenantSignInPolicy;
import java.time.Clock;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds the account for the email typed on the login page. The returned principal's name is the user
 * id, so the authorization server writes the id (not the email) into {@code sub}. A standard
 * {@link User} is used because the principal is stored in {@code oauth2_authorization} as JSON.
 */
@Service
public class AccountUserDetailsService implements UserDetailsService {

    private final UserAccountRepository accounts;
    private final TenantSignInPolicy tenants;
    private final Clock clock;

    public AccountUserDetailsService(UserAccountRepository accounts, TenantSignInPolicy tenants, Clock clock) {
        this.accounts = accounts;
        this.tenants = tenants;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) {
        UserAccount account = accounts.findActiveByEmail(UserAccount.normalize(email))
                .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
        return User.withUsername(account.getId().toString())
                .password(account.getPasswordHash() == null ? "{noop}" : account.getPasswordHash())
                .disabled(account.getStatus() != UserStatus.ACTIVE
                        || account.getPasswordHash() == null
                        || !tenants.allowsSignIn(account.getTenantId()))
                .accountLocked(account.isLocked(clock.instant()))
                .authorities("USER")
                .build();
    }
}
