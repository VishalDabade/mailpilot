package com.mailpilot.identity.account.application;

import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates the start-up accounts once; an existing account with the same email is left as it is. */
@Service
public class AccountSeeder {

    private static final Logger log = LoggerFactory.getLogger(AccountSeeder.class);

    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;

    public AccountSeeder(UserAccountRepository accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    @Transactional
    public void ensureStaff(String email, String name, String password) {
        if (accounts.findByEmailNormalized(UserAccount.normalize(email)).isEmpty()) {
            UserAccount created = accounts.save(UserAccount.staff(email, name, passwords.encode(password)));
            log.info("Staff account created: {} ({})", created.getEmail(), created.getId());
        }
    }

    @Transactional
    public void ensureCompanyUser(UUID tenantId, String email, String name, String password) {
        if (accounts.findByEmailNormalized(UserAccount.normalize(email)).isEmpty()) {
            UserAccount created =
                    accounts.save(UserAccount.companyUser(tenantId, email, name, passwords.encode(password)));
            log.info("Company account created: {} ({})", created.getEmail(), created.getId());
        }
    }
}
