package com.mailpilot.identity.account.application;

import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.identity.account.domain.CompanyEmailCopy;
import com.mailpilot.identity.account.domain.CompanyEmailCopyRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The company's own email settings (Company Settings, kept by platform-service): when switched on,
 * invitations, password resets and password-changed notices go out through them instead of MailPilot's
 * mail server.
 */
@Service
public class CompanyEmail {

    public static final String CHANGED = "platform.company-email.changed.v1";
    static final String PASSWORD_CONTEXT = "company_smtp_password";

    /** What platform-service sends. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Changed(
            boolean enabled,
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            Integer port,
            String security,
            String username,
            String passwordEnc,
            long version) {}

    /** The settings to send with, the password readable. {@code security}: NONE, STARTTLS or SSL. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Smtp(
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            int port,
            String security,
            String username,
            String password) {}

    private final CompanyEmailCopyRepository copies;
    private final EnvelopeEncryptor crypto;
    private final Clock clock;

    public CompanyEmail(CompanyEmailCopyRepository copies, EnvelopeEncryptor crypto, Clock clock) {
        this.copies = copies;
        this.crypto = crypto;
        this.clock = clock;
    }

    @Transactional
    public void take(Changed c) {
        CompanyEmailCopy copy = copies.findById(CompanyEmailCopy.THE_ONE).orElseGet(CompanyEmailCopy::new);
        boolean changed = copy.take(
                new CompanyEmailCopy.Values(
                        c.enabled(),
                        c.fromEmail(),
                        c.fromName(),
                        c.replyTo(),
                        c.host(),
                        c.port(),
                        c.security(),
                        c.username(),
                        c.passwordEnc()),
                c.version(),
                Instant.now(clock));
        if (changed) {
            copies.save(copy);
        }
    }

    /** The company's settings when they are switched on and complete. */
    @Transactional(readOnly = true)
    public Optional<Smtp> active() {
        return copies.findById(CompanyEmailCopy.THE_ONE)
                .map(CompanyEmailCopy::values)
                .filter(v -> v.enabled() && v.host() != null && v.fromEmail() != null)
                .map(v -> new Smtp(
                        v.fromEmail(),
                        v.fromName(),
                        v.replyTo(),
                        v.host(),
                        v.port() == null ? 587 : v.port(),
                        v.security() == null ? "STARTTLS" : v.security(),
                        v.username(),
                        v.passwordEnc() == null ? null : crypto.decryptToString(v.passwordEnc(), PASSWORD_CONTEXT)));
    }
}
