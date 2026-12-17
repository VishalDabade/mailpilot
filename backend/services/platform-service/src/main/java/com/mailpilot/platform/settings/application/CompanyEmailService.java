package com.mailpilot.platform.settings.application;

import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.platform.settings.domain.CompanyEmail;
import com.mailpilot.platform.settings.domain.CompanyEmailRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The company's own email settings (Company Settings): the From address and SMTP server used for its
 * emails to its people. When switched on, invitations and password resets (sent by identity-service, which
 * gets every change through {@link #CHANGED}) and notifications go through it; off, MailPilot's own mail
 * server is used. The password is stored encrypted and never returned.
 */
@Service
public class CompanyEmailService {

    public static final String CHANGED = "platform.company-email.changed.v1";
    /** The encryption context identity-service reads the password with. */
    public static final String PASSWORD_CONTEXT = "company_smtp_password";

    private static final Set<String> SECURITY = Set.of("NONE", "STARTTLS", "SSL");
    private static final Pattern EMAIL =
            Pattern.compile("^[^\\s@<>()\",;:\\\\\\[\\]]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final Pattern HOST = Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$");

    /** The settings to send with, the password readable (for this service's own mail sender). */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Smtp(
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            int port,
            String security,
            String username,
            String password,
            long version) {}

    /**
     * What the settings page shows (never the password).
     *
     * @param hasPassword a password is saved
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record View(
            boolean enabled,
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            Integer port,
            String security,
            String username,
            boolean hasPassword,
            Instant lastTestAt,
            Boolean lastTestOk,
            String lastTestMessage,
            long version) {}

    /** What is typed. {@code password}: empty keeps the saved one; {@code clearPassword} removes it. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Input(
            boolean enabled,
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            Integer port,
            String security,
            String username,
            String password,
            boolean clearPassword) {}

    /** What identity-service is told; the password stays encrypted (both services share the key). */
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

    /** Sends one test email with given settings; throws with a sentence people can act on. */
    public interface Tester {
        void sendTest(Smtp smtp, String to, String toName);
    }

    private final CompanyEmailRepository repo;
    private final EnvelopeEncryptor crypto;
    private final EventPublisher events;
    private final Tester tester;
    private final Clock clock;

    public CompanyEmailService(
            CompanyEmailRepository repo,
            EnvelopeEncryptor crypto,
            EventPublisher events,
            @org.springframework.context.annotation.Lazy Tester tester,
            Clock clock) {
        this.repo = repo;
        this.crypto = crypto;
        this.events = events;
        this.tester = tester;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public View get() {
        return view(repo.findById(CompanyEmail.THE_ONE).orElse(null));
    }

    /** The settings to send with, when switched on and complete. */
    @Transactional(readOnly = true)
    public Optional<Smtp> active() {
        return repo.findById(CompanyEmail.THE_ONE)
                .filter(e -> e.values().enabled())
                .map(this::smtp);
    }

    @Transactional
    public View update(long expectedVersion, Input in) {
        CompanyEmail e = repo.findById(CompanyEmail.THE_ONE).orElseGet(CompanyEmail::empty);
        long current = e.getVersion() == null ? 0 : e.getVersion();
        if (e.getVersion() != null && current != expectedVersion) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed these settings; reload them");
        }
        CompanyEmail.Values v = checked(in);
        e.change(v);
        if (v.username() == null || in.clearPassword()) {
            e.storePassword(null);
        } else if (in.password() != null && !in.password().isEmpty()) {
            if (in.password().length() > 500) {
                throw rule("PASSWORD_TOO_LONG", "password", "At most 500 characters");
            }
            e.storePassword(crypto.encrypt(in.password(), PASSWORD_CONTEXT));
        }
        CompanyEmail saved = repo.saveAndFlush(e);
        events.publish(
                CHANGED,
                "company/email",
                new Changed(
                        v.enabled(),
                        v.fromEmail(),
                        v.fromName(),
                        v.replyTo(),
                        v.host(),
                        v.port(),
                        v.security(),
                        v.username(),
                        saved.getPasswordEnc(),
                        saved.getVersion() == null ? 0 : saved.getVersion()));
        return view(saved);
    }

    /**
     * Sends a test email to the person signed in with the saved settings (also when switched off, to try
     * them first); the result is kept. Not in a transaction: it waits on the mail server.
     */
    public View test() {
        CompanyEmail e = repo.findById(CompanyEmail.THE_ONE)
                .orElseThrow(() -> new BusinessRuleException("NOT_SET", "Save the email settings first"));
        CompanyEmail.Values v = e.values();
        if (v.host() == null || v.fromEmail() == null) {
            throw new BusinessRuleException("NOT_SET", "Fill in the From address and the SMTP server first");
        }
        var me = MailPilotSecurity.currentUser()
                .orElseThrow(() -> new BusinessRuleException("NO_ADDRESS", "Sign in again"));
        if (me.email() == null || me.email().isBlank()) {
            throw new BusinessRuleException("NO_ADDRESS", "Your account has no email address to send the test to");
        }
        Instant now = Instant.now(clock);
        try {
            tester.sendTest(smtp(e), me.email(), me.name());
            repo.recordTest(CompanyEmail.THE_ONE, now, true, "A test email was sent to " + me.email());
        } catch (RuntimeException ex) {
            String message = ex.getMessage() == null ? "The test email could not be sent" : ex.getMessage();
            repo.recordTest(
                    CompanyEmail.THE_ONE, now, false, message.length() > 500 ? message.substring(0, 500) : message);
        }
        return get();
    }

    // ---- helpers

    private Smtp smtp(CompanyEmail e) {
        CompanyEmail.Values v = e.values();
        String password =
                e.getPasswordEnc() == null ? null : crypto.decryptToString(e.getPasswordEnc(), PASSWORD_CONTEXT);
        return new Smtp(
                v.fromEmail(),
                v.fromName(),
                v.replyTo(),
                v.host(),
                v.port() == null ? 587 : v.port(),
                v.security() == null ? "STARTTLS" : v.security(),
                v.username(),
                password,
                e.getVersion() == null ? 0 : e.getVersion());
    }

    /** Switched on, everything sending needs must be there; off, what is filled in is still checked. */
    private static CompanyEmail.Values checked(Input in) {
        String from = blank(in.fromEmail()) ? null : address(in.fromEmail(), "fromEmail", "Enter a valid From address");
        String name = blank(in.fromName())
                ? null
                : in.fromName().replaceAll("[\\p{Cntrl}\"<>]", "").trim();
        if (name != null && name.length() > 100) {
            throw rule("NAME_TOO_LONG", "fromName", "At most 100 characters");
        }
        String replyTo =
                blank(in.replyTo()) ? null : address(in.replyTo(), "replyTo", "Enter a valid reply-to address");
        String host = blank(in.host()) ? null : in.host().trim().toLowerCase(Locale.ROOT);
        if (host != null && (host.length() > 255 || !HOST.matcher(host).matches())) {
            throw rule("INVALID_HOST", "host", "Enter only the server's name, for example smtp.yourcompany.com");
        }
        if (in.port() != null && (in.port() < 1 || in.port() > 65535)) {
            throw rule("INVALID_PORT", "port", "Enter a port from 1 to 65535 (usually 587, 465 or 25)");
        }
        String security = blank(in.security()) ? null : in.security().trim().toUpperCase(Locale.ROOT);
        if (security != null && !SECURITY.contains(security)) {
            throw rule("INVALID_SECURITY", "security", "Choose None, STARTTLS or SSL/TLS");
        }
        String username = blank(in.username()) ? null : in.username().trim();
        if (username != null && username.length() > 320) {
            throw rule("USERNAME_TOO_LONG", "username", "At most 320 characters");
        }
        if (in.enabled()) {
            if (from == null) {
                throw rule("FROM_REQUIRED", "fromEmail", "Enter the address your company's emails come from");
            }
            if (host == null) {
                throw rule("HOST_REQUIRED", "host", "Enter your SMTP server, for example smtp.hostinger.com");
            }
            if (in.port() == null) {
                throw rule("PORT_REQUIRED", "port", "Enter the port (usually 587)");
            }
            if (security == null) {
                throw rule("SECURITY_REQUIRED", "security", "Choose the security");
            }
        }
        return new CompanyEmail.Values(in.enabled(), from, name, replyTo, host, in.port(), security, username);
    }

    private static String address(String raw, String field, String message) {
        String a = raw.trim();
        if (a.length() > 320 || !EMAIL.matcher(a).matches()) {
            throw rule("INVALID_EMAIL", field, message);
        }
        return a;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static View view(CompanyEmail e) {
        if (e == null) {
            return new View(false, null, null, null, null, 587, "STARTTLS", null, false, null, null, null, 0);
        }
        CompanyEmail.Values v = e.values();
        return new View(
                v.enabled(),
                v.fromEmail(),
                v.fromName(),
                v.replyTo(),
                v.host(),
                v.port(),
                v.security(),
                v.username(),
                e.getPasswordEnc() != null,
                e.getLastTestAt(),
                e.getLastTestOk(),
                e.getLastTestMessage(),
                e.getVersion() == null ? 0 : e.getVersion());
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
