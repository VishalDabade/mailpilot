package com.mailpilot.identity.account.application;

import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.IdentityEvents;
import com.mailpilot.identity.account.domain.PasswordPolicy;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Self-service sign-up of a new company (plan 3.1, 35.1). Creates the owner as
 * {@code PENDING_VERIFICATION} in a new tenant, publishes {@code TenantSignupRequested} (platform-service
 * provisions the company and identity then grants Owner) and sends the verification email. An email
 * that already has an account gets the same answer as a new one, so sign-up does not reveal accounts.
 */
@Service
public class SignupService {

    private static final Logger log = LoggerFactory.getLogger(SignupService.class);
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]{1,64}@[^\\s@]+\\.[^\\s@]{2,}$");

    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final EmailVerificationService verification;
    private final OutboxEventPublisher events;
    private final TransactionTemplate tx;

    public SignupService(
            UserAccountRepository accounts,
            PasswordEncoder passwords,
            EmailVerificationService verification,
            OutboxEventPublisher events,
            PlatformTransactionManager txManager) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.verification = verification;
        this.events = events;
        this.tx = new TransactionTemplate(txManager);
    }

    public record SignupRequest(
            String name, String email, String companyName, String password, boolean acceptedTerms, String timeZone) {}

    /** Field name → message; empty when the form is valid. */
    public Map<String, String> validate(SignupRequest r) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (blank(r.name())) {
            errors.put("name", "Enter your name.");
        } else if (r.name().strip().length() > 120) {
            errors.put("name", "Use at most 120 characters.");
        }
        if (blank(r.email())) {
            errors.put("email", "Enter your work email.");
        } else if (r.email().strip().length() > 254
                || !EMAIL.matcher(r.email().strip()).matches()) {
            errors.put("email", "Enter a valid email address, like name@company.com.");
        }
        if (blank(r.companyName())) {
            errors.put("companyName", "Enter your company name.");
        } else if (r.companyName().strip().length() < 2
                || r.companyName().strip().length() > 160) {
            errors.put("companyName", "Use 2 to 160 characters.");
        }
        List<String> problems = PasswordPolicy.violations(r.password(), r.email(), r.name());
        if (!problems.isEmpty()) {
            errors.put("password", String.join(" ", problems));
        }
        if (!r.acceptedTerms()) {
            errors.put("acceptedTerms", "Accept the terms of service to continue.");
        }
        return errors;
    }

    /** Call only with a valid request. Always ends the same way for the visitor: "check your email". */
    public void signUp(SignupRequest r) {
        String email = r.email().strip();
        var existing = accounts.findActiveByEmail(UserAccount.normalize(email));
        if (existing.isPresent()) {
            if (existing.get().getStatus() == UserStatus.PENDING_VERIFICATION) {
                verification.resend(email);
            }
            log.info("Sign-up for an email that already has an account; no new account created");
            return;
        }
        UUID tenantId = UuidV7.next();
        try (TenantContext.Scope ignored = TenantContext.bind(tenantId, null, null)) {
            tx.executeWithoutResult(status -> create(tenantId, email, r));
        } catch (DataIntegrityViolationException raced) {
            log.info("Sign-up raced with another for the same email; no new account created");
        }
    }

    private void create(UUID tenantId, String email, SignupRequest r) {
        String zone = validZone(r.timeZone());
        UserAccount owner = UserAccount.tenantUser(tenantId, email, r.name().strip(), UserStatus.PENDING_VERIFICATION);
        owner.setPasswordHash(passwords.encode(r.password()));
        accounts.saveAndFlush(owner);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenantId", tenantId.toString());
        payload.put("companyName", r.companyName().strip());
        payload.put("ownerUserId", owner.getId().toString());
        payload.put("timeZone", zone);
        payload.put("locale", "en");
        events.publish(IdentityEvents.TENANT_SIGNUP_REQUESTED, 1, "Tenant", tenantId, payload);
        verification.issue(owner);
        log.info("Sign-up: tenant {} requested, owner {} pending verification", tenantId, owner.getId());
    }

    private static String validZone(String zone) {
        try {
            return zone == null || zone.isBlank()
                    ? "Asia/Kolkata"
                    : ZoneId.of(zone).getId();
        } catch (RuntimeException e) {
            return "Asia/Kolkata";
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
