package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read access to accounts for the API layer. */
@Service
public class AccountDirectory {

    private final UserAccountRepository accounts;

    public AccountDirectory(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    /** Profile fields of an account. */
    public record AccountView(
            UUID id, String email, String name, String locale, String timeZone, Instant lastLoginAt) {}

    @Transactional(readOnly = true)
    public AccountView get(UUID id) {
        UserAccount a = accounts.findById(id)
                .filter(account -> !account.isDeleted())
                .orElseThrow(() -> new NotFoundException("Account not found."));
        return new AccountView(
                a.getId(), a.getEmail(), a.getName(), a.getLocale(), a.getTimeZone(), a.getLastLoginAt());
    }
}
